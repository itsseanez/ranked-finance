package com.rankedfinance.auth;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.households.InviteService;
import com.rankedfinance.user.CurrentHouseholdFilter;
import com.rankedfinance.user.PersonPrincipal;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Locale;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Opening an invite link (spec, Invites). Anyone may call it (SecurityConfig); what happens depends
 * on who is asking:
 *
 * <ul>
 *   <li>Not signed in, with an email nobody has: starts an invite session (InviteSession) that can
 *       only register a passkey; the person is created when that succeeds (InviteRegistration).
 *   <li>Not signed in, with a person's email: {@code signInFirst}; they sign in, then open the link
 *       again.
 *   <li>Signed in as the person with that email: joins and switches to the household.
 *   <li>Signed in as anyone else: 409 {@code sign_out_first}, and the invite stays open.
 * </ul>
 *
 * A token that is unknown, expired, used, or revoked gets one answer, and counts as a failure for
 * the client's IP address (AttemptLimiter). It lives in auth, not households, because it starts the
 * invite session; households never depends on auth.
 */
@RestController
class InviteAcceptController {

    /** The one message for every reason an invite can't be used. */
    static final String INVALID = "This invite link isn't valid. Ask for a new one.";

    // user_entities.name (the passkey's user name, which is the email) holds 100 characters.
    private static final int MAX_EMAIL_LENGTH = 100;
    // The same limit as renaming yourself (PATCH /me, MeController), counted in code points.
    private static final int MAX_NAME_LENGTH = 60;

    record AcceptInviteRequest(String token, String displayName, String email) {
        // Spring MVC logs parsed request bodies at DEBUG; keep the token out of the logs.
        @Override
        public String toString() {
            return "AcceptInviteRequest[token=<redacted>]";
        }
    }

    /**
     * {@code signInFirst}: the email belongs to a person, who signs in and opens the link again.
     * {@code joined}: the signed-in person joined and the session switched to the household.
     * Neither: an invite session started; register a passkey next.
     */
    record AcceptInviteResponse(boolean signInFirst, boolean joined) {}

    record PreviewInviteRequest(String token) {
        // Spring MVC logs parsed request bodies at DEBUG; keep the token out of the logs.
        @Override
        public String toString() {
            return "PreviewInviteRequest[token=<redacted>]";
        }
    }

    /** {@code invitedBy} is null when the person who made the invite is no longer a member. */
    record InvitePreviewResponse(String householdName, String invitedBy, Role role) {}

    private final InviteService invites;
    private final InviteSession inviteSession;
    private final AttemptLimiter limiter;
    private final UserRepository users;

    InviteAcceptController(
            InviteService invites,
            InviteSession inviteSession,
            AttemptLimiter limiter,
            UserRepository users) {
        this.invites = invites;
        this.inviteSession = inviteSession;
        this.limiter = limiter;
        this.users = users;
    }

    /**
     * What the invite page shows before anyone joins (plan Decisions): the household, who invited
     * them, and the role. Only a token holder learns these; a bad token gets the same answer as
     * accept's and counts toward the same limit. It doesn't use the invite.
     */
    @PostMapping("/api/v1/invites/preview")
    InvitePreviewResponse preview(
            @RequestBody PreviewInviteRequest body, HttpServletRequest request) {
        String client = allowedClient(request);
        InviteService.InvitePreview preview =
                invites.preview(body.token()).orElseThrow(() -> invalid(client));
        return new InvitePreviewResponse(
                preview.householdName(), preview.invitedBy(), preview.role());
    }

    @PostMapping("/api/v1/invites/accept")
    AcceptInviteResponse accept(
            @RequestBody AcceptInviteRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        String client = allowedClient(request);
        InviteService.Invitation invitation =
                invites.find(body.token()).orElseThrow(() -> invalid(client));
        String email = email(body.email());
        Authentication signedIn =
                SecurityContextHolder.getContextHolderStrategy().getContext().getAuthentication();
        if (signedIn != null && signedIn.getPrincipal() instanceof PersonPrincipal person) {
            return joinAsSignedIn(invitation, person, email, request, response);
        }
        if (users.findByEmailIgnoringCase(email).isPresent()) {
            // Counted like a failure: one valid token mustn't allow probing emails without limit.
            limiter.fail(client);
            return new AcceptInviteResponse(true, false);
        }
        inviteSession.start(invitation, email, displayName(body.displayName()), request, response);
        return new AcceptInviteResponse(false, false);
    }

    /** The client's limiter key, after checking it isn't over the limit. */
    private String allowedClient(HttpServletRequest request) {
        // No forwarded-headers setup exists, so this is the direct peer (see the task report).
        String client = AttemptLimiter.clientKey(request.getRemoteAddr());
        if (!limiter.allow(client)) {
            throw new ApiException(
                    ErrorCode.TOO_MANY_ATTEMPTS, "Too many tries. Wait a few minutes, then retry.");
        }
        return client;
    }

    /** Counts a bad token against the client and answers with the one invalid message. */
    private ApiException invalid(String client) {
        limiter.fail(client);
        return new ApiException(ErrorCode.INVITE_INVALID, INVALID);
    }

    private AcceptInviteResponse joinAsSignedIn(
            InviteService.Invitation invitation,
            PersonPrincipal person,
            String email,
            HttpServletRequest request,
            HttpServletResponse response) {
        if (!lower(person.email()).equals(lower(email))) {
            throw new ApiException(
                    ErrorCode.SIGN_OUT_FIRST,
                    "You're signed in as someone else. Sign out first, then open the link again.");
        }
        switch (invites.joinExisting(invitation, person.id())) {
            case ALREADY_MEMBER ->
                    throw new ApiException(
                            ErrorCode.CONFLICT, "You're already a member of that household.");
            case UNAVAILABLE -> throw new ApiException(ErrorCode.INVITE_INVALID, INVALID);
            case JOINED -> {
                inviteSession.rotate(request, response);
                CurrentHouseholdFilter.remember(
                        request.getSession(), person.id(), invitation.householdId());
                return new AcceptInviteResponse(false, true);
            }
        }
        throw new IllegalStateException("unreachable");
    }

    private static String email(String value) {
        String email = value == null ? "" : value.strip();
        if (email.isEmpty()) {
            throw ApiException.invalidField("email", "Email is required.");
        }
        if (email.length() > MAX_EMAIL_LENGTH || !email.matches("[^@\\s]+@[^@\\s]+")) {
            throw ApiException.invalidField("email", "Enter a valid email address.");
        }
        return email;
    }

    private static String displayName(String value) {
        String name = value == null ? "" : value.strip();
        if (name.isEmpty()) {
            throw ApiException.invalidField("displayName", "Name is required.");
        }
        if (name.codePointCount(0, name.length()) > MAX_NAME_LENGTH) {
            throw ApiException.invalidField(
                    "displayName", "Name must be at most " + MAX_NAME_LENGTH + " characters.");
        }
        return name;
    }

    private static String lower(String value) {
        return value.toLowerCase(Locale.ROOT);
    }
}
