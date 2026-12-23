package com.rankedfinance.households;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.user.Household;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Invites (spec, Invites): an admin creates a single-use link, and the person who opens it joins
 * the household with the invited role. The token is 32 random bytes (base64url), shown once; only
 * its SHA-256 hash is stored. An invite is open for 3 days, until it is used or revoked.
 *
 * <p>Creating, listing and revoking run in the admin's request, already in the household. Finding
 * an invite by token runs with no household (V38's definer lookup). Joining sets the invite's
 * household itself, since the person joining is working somewhere else, or nowhere yet.
 *
 * <p>The auth module calls this for the accept step and the invite session; this module never
 * depends on auth (no package cycle, ModularityTest).
 */
@Service
public class InviteService {

    static final Duration LIFETIME = Duration.ofDays(3);
    private static final int TOKEN_BYTES = 32;
    // A real token is 43 characters; anything far longer isn't worth hashing.
    private static final int MAX_TOKEN_LENGTH = 100;

    /** A new invite: its id, and the token, which is never readable again. */
    public record CreatedInvite(UUID id, String token) {
        @Override
        public String toString() {
            return "CreatedInvite[id=" + id + ", token=<redacted>]";
        }
    }

    /** An open invite, as an admin's list shows it (no token: only its hash is stored). */
    public record PendingInvite(
            UUID id, Role role, String name, Instant createdAt, Instant expiresAt) {}

    /**
     * What an invite link's holder may see before joining: the household, who invited them (null
     * when that person is no longer a member), and the role.
     */
    public record InvitePreview(String householdName, String invitedBy, Role role) {}

    /**
     * An open invite found by its token. It keeps the token's hash, so a link replaced since (Copy
     * link, {@link #refreshToken}) no longer counts as this invite.
     */
    public record Invitation(UUID id, UUID householdId, Role role, byte[] tokenHash) {
        @Override
        public String toString() {
            return "Invitation[id=" + id + ", householdId=" + householdId + "]";
        }
    }

    /** What happened when a signed-in person used an invite. */
    public enum Joined {
        JOINED,
        /** They are already in that household; the invite stays open. */
        ALREADY_MEMBER,
        /** Used, revoked, or expired since it was found. */
        UNAVAILABLE
    }

    /** The invite can't be used (any reason), or the email is taken; the join is rolled back. */
    public static class InviteUnavailableException extends RuntimeException {
        InviteUnavailableException() {
            super("invite unavailable");
        }
    }

    private final SecureRandom random = new SecureRandom();
    private final InviteRepository invites;
    private final UserRepository users;
    private final MembershipRepository memberships;
    private final HouseholdRepository households;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final List<String> origins;

    /**
     * {@code @Value} injects one configuration property: here the browser origins passkeys may be
     * used from (WEBAUTHN_ORIGINS), the first of which is the app's own address, used for the link.
     */
    InviteService(
            InviteRepository invites,
            UserRepository users,
            MembershipRepository memberships,
            HouseholdRepository households,
            TransactionTemplate transactions,
            Clock clock,
            @Value("${app.webauthn.origins}") List<String> origins) {
        this.invites = invites;
        this.users = users;
        this.memberships = memberships;
        this.households = households;
        this.transactions = transactions;
        this.clock = clock;
        this.origins = origins;
    }

    /** Creates an invite to the current household. Run in that household. */
    public CreatedInvite create(UUID householdId, UUID createdBy, Role role, String name) {
        String token = newToken();
        UUID id = UUID.randomUUID();
        Instant now = clock.instant();
        invites.insert(
                id, householdId, role, name, hash(token), createdBy, now, now.plus(LIFETIME));
        return new CreatedInvite(id, token);
    }

    /**
     * The link to show the admin once. The token goes after '#', which browsers never send to a
     * server, so it can't reach a server or proxy log. The address is the admin's own browser
     * origin when it is one of the configured origins, else the first configured one.
     */
    public String url(String token, String requestOrigin) {
        String base =
                requestOrigin != null && origins.contains(requestOrigin)
                        ? requestOrigin
                        : origins.getFirst();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/invite#" + token;
    }

    /** The household's open invites. Run in that household. */
    public List<PendingInvite> pending(UUID householdId) {
        return invites.pending(householdId, clock.instant());
    }

    /** Revokes an open invite; false when the household has no such open invite. */
    public boolean revoke(UUID householdId, UUID inviteId) {
        return invites.revoke(householdId, inviteId, clock.instant());
    }

    /**
     * A new token for an open invite, replacing the old one (which stops working) and restarting
     * its 3 days. Empty when the household has no such open invite. Run in that household.
     */
    public Optional<String> refreshToken(UUID householdId, UUID inviteId) {
        String token = newToken();
        Instant now = clock.instant();
        return invites.replaceToken(householdId, inviteId, hash(token), now, now.plus(LIFETIME))
                ? Optional.of(token)
                : Optional.empty();
    }

    /**
     * What the holder of this token may see (plan Decisions): empty for any reason the invite can't
     * be used, like {@link #find}. Finds the household with no household set, then reads inside it.
     * Doesn't use the invite.
     */
    public Optional<InvitePreview> preview(String token) {
        return find(token)
                .map(
                        invitation ->
                                HouseholdContext.call(
                                        invitation.householdId(), () -> previewOf(invitation)));
    }

    private InvitePreview previewOf(Invitation invitation) {
        UUID household = invitation.householdId();
        String householdName = households.find(household).map(Household::name).orElse(null);
        String invitedBy =
                invites.createdBy(household, invitation.id())
                        .filter(person -> memberships.role(household, person).isPresent())
                        .flatMap(users::findById)
                        .map(user -> user.displayName())
                        .orElse(null);
        return new InvitePreview(householdName, invitedBy, invitation.role());
    }

    /**
     * The open invite with this token. Empty for any reason it can't be used (unknown, expired,
     * used, revoked), so callers can't tell them apart.
     */
    public Optional<Invitation> find(String token) {
        if (token == null || token.isEmpty() || token.length() > MAX_TOKEN_LENGTH) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        byte[] tokenHash = hash(token);
        return invites.findByTokenHash(tokenHash)
                .filter(
                        found ->
                                found.usedAt() == null
                                        && found.revokedAt() == null
                                        && found.expiresAt().isAfter(now))
                .map(
                        found ->
                                new Invitation(
                                        found.id(), found.householdId(), found.role(), tokenHash));
    }

    /**
     * Whether an invite found earlier is still open (not used, revoked, expired, or given a new
     * link since). Sets the invite's household itself, so it works from an invite session, which
     * has none.
     */
    public boolean isOpen(Invitation invitation) {
        return HouseholdContext.call(
                invitation.householdId(),
                () ->
                        invites.isOpen(
                                invitation.householdId(),
                                invitation.id(),
                                invitation.tokenHash(),
                                clock.instant()));
    }

    /**
     * Adds a signed-in person to the invite's household and makes it their last-used one, in one
     * transaction in that household.
     */
    public Joined joinExisting(Invitation invitation, UUID personId) {
        return HouseholdContext.call(
                invitation.householdId(),
                () ->
                        transactions.execute(
                                status -> {
                                    UUID household = invitation.householdId();
                                    if (memberships.role(household, personId).isPresent()) {
                                        return Joined.ALREADY_MEMBER;
                                    }
                                    if (!invites.markUsed(
                                            household,
                                            invitation.id(),
                                            invitation.tokenHash(),
                                            clock.instant())) {
                                        return Joined.UNAVAILABLE;
                                    }
                                    memberships.add(household, personId, invitation.role());
                                    users.setCurrentHousehold(personId, household);
                                    return Joined.JOINED;
                                }));
    }

    /**
     * Creates the person who registered a passkey through an invite session, adds them to the
     * household, and marks the invite used. It joins the caller's transaction ({@code MANDATORY}:
     * fails if there is none), which also holds the passkey's insert, so a refused join rolls the
     * passkey back too. The caller works in the invite's household.
     *
     * @throws InviteUnavailableException when the invite is no longer open or the email is taken
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID joinAsNewPerson(Invitation invitation, String email, String displayName) {
        if (!HouseholdContext.current().equals(Optional.of(invitation.householdId()))) {
            throw new IllegalStateException("join in the invite's household");
        }
        if (users.findByEmailIgnoringCase(email).isPresent()
                || !invites.markUsed(
                        invitation.householdId(),
                        invitation.id(),
                        invitation.tokenHash(),
                        clock.instant())) {
            throw new InviteUnavailableException();
        }
        UUID person = users.createPerson(email, displayName);
        memberships.add(invitation.householdId(), person, invitation.role());
        users.setCurrentHousehold(person, invitation.householdId());
        return person;
    }

    private String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
