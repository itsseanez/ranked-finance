package com.rankedfinance.households;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Invites (spec, Invites): a random token shown once and stored only as its SHA-256 hash, valid for
 * 3 days, single use, revocable. Runs as the app's role, so row-level security applies, and with no
 * test transaction, because joining sets the invite's household on the connections it borrows.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestPropertySource(properties = "app.webauthn.origins=https://money.example.com")
@Import({
    TestcontainersConfiguration.class,
    FixedClock.class,
    InviteService.class,
    InviteRepository.class,
    UserRepository.class,
    MembershipRepository.class,
    HouseholdRepository.class
})
class InviteServiceTest {

    @Autowired InviteService invites;
    @Autowired InviteRepository repository;
    @Autowired UserRepository users;
    @Autowired MembershipRepository memberships;
    @Autowired HouseholdRepository households;
    @Autowired TransactionTemplate transactions;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;

    UUID admin;
    UUID household;

    @BeforeEach
    void setUp() {
        admin = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, admin);
        // Like a request from this household's admin.
        TestHousehold.enter(household);
    }

    @AfterEach
    void clean() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void tokenIsStoredOnlyAsAHash() throws Exception {
        InviteService.CreatedInvite created = create(Role.MEMBER, "Sam");

        // 32 random bytes, base64url without padding.
        assertThat(Base64.getUrlDecoder().decode(created.token())).hasSize(32);
        assertThat(created.token()).matches("[A-Za-z0-9_-]{43}");
        byte[] stored =
                TestHousehold.call(
                        household,
                        () ->
                                jdbc.sql("select token_hash from invitations where id = :id")
                                        .param("id", created.id())
                                        .query(byte[].class)
                                        .single());
        assertThat(stored).isEqualTo(sha256(created.token()));
        String row =
                TestHousehold.call(
                        household,
                        () ->
                                jdbc.sql("select i::text from invitations i where id = :id")
                                        .param("id", created.id())
                                        .query(String.class)
                                        .single());
        assertThat(row).doesNotContain(created.token());
        // The link carries the token after '#', so it never reaches a server log.
        assertThat(invites.url(created.token(), null))
                .isEqualTo("https://money.example.com/invite#" + created.token());
    }

    @Test
    void inviteExpiresAfterThreeDays() {
        InviteService.CreatedInvite created = create(Role.GUEST, null);

        assertThat(
                        TestHousehold.call(
                                household,
                                () ->
                                        jdbc.sql(
                                                        "select expires_at from invitations"
                                                                + " where id = :id")
                                                .param("id", created.id())
                                                .query(Instant.class)
                                                .single()))
                .isEqualTo(FixedClock.NOW.plus(Duration.ofDays(3)));
        assertThat(later(Duration.ofDays(3).minusSeconds(1)).find(created.token())).isPresent();
        assertThat(later(Duration.ofDays(3)).find(created.token())).isEmpty();
        assertThat(later(Duration.ofDays(3)).pending(household)).isEmpty();
    }

    @Test
    void inviteIsSingleUse() {
        InviteService.CreatedInvite created = create(Role.MEMBER, null);
        UUID ann = TestOwner.createPerson(jdbc, "ann@example.com", "Ann");
        UUID bob = TestOwner.createPerson(jdbc, "bob@example.com", "Bob");
        InviteService.Invitation invitation = invites.find(created.token()).orElseThrow();

        assertThat(invites.joinExisting(invitation, ann)).isEqualTo(InviteService.Joined.JOINED);
        assertThat(invites.joinExisting(invitation, bob))
                .isEqualTo(InviteService.Joined.UNAVAILABLE);

        assertThat(invites.find(created.token())).isEmpty();
        assertThat(memberships.role(household, ann)).contains(Role.MEMBER);
        assertThat(memberships.role(household, bob)).isEmpty();
        assertThat(users.currentHouseholdId(ann)).contains(household);
        assertThat(invites.pending(household)).isEmpty();
        // A new person can't use it either.
        assertThatThrownBy(() -> joinAsNewPerson(invitation, "cat@example.com"))
                .isInstanceOf(InviteService.InviteUnavailableException.class);
        assertThat(users.findByEmail("cat@example.com")).isEmpty();
    }

    @Test
    void revokedInviteIsInvalid() {
        InviteService.CreatedInvite created = create(Role.ADMIN, "Kim");
        InviteService.Invitation invitation = invites.find(created.token()).orElseThrow();

        assertThat(invites.revoke(household, created.id())).isTrue();

        assertThat(invites.find(created.token())).isEmpty();
        assertThat(invites.pending(household)).isEmpty();
        UUID ann = TestOwner.createPerson(jdbc, "ann@example.com", "Ann");
        assertThat(invites.joinExisting(invitation, ann))
                .isEqualTo(InviteService.Joined.UNAVAILABLE);
        // Revoking twice, or another household's invite, finds nothing.
        assertThat(invites.revoke(household, created.id())).isFalse();
        assertThat(invites.revoke(TestOwner.householdOf(jdbc, ann), created.id())).isFalse();
    }

    @Test
    void newPersonIsCreatedWithTheInvitedRole() {
        InviteService.CreatedInvite created = create(Role.GUEST, null);
        InviteService.Invitation invitation = invites.find(created.token()).orElseThrow();

        UUID cat = joinAsNewPerson(invitation, "Cat@Example.com");

        assertThat(users.findByEmail("Cat@Example.com")).isPresent();
        assertThat(memberships.role(household, cat)).contains(Role.GUEST);
        assertThat(users.currentHouseholdId(cat)).contains(household);
        assertThat(invites.find(created.token())).isEmpty();
    }

    @Test
    void emailsMatchIgnoringCase() {
        TestOwner.createPerson(jdbc, "ann@example.com", "Ann");
        InviteService.Invitation invitation =
                invites.find(create(Role.MEMBER, null).token()).orElseThrow();

        assertThat(users.findByEmailIgnoringCase("ANN@example.COM")).isPresent();
        assertThatThrownBy(() -> joinAsNewPerson(invitation, "Ann@Example.com"))
                .isInstanceOf(InviteService.InviteUnavailableException.class);
        assertThat(invites.find(create(Role.MEMBER, null).token())).isPresent();
    }

    @Test
    void pendingListsOnlyOpenInvitesOfThisHousehold() {
        InviteService.CreatedInvite open = create(Role.MEMBER, "Sam");
        InviteService.CreatedInvite revoked = create(Role.GUEST, null);
        invites.revoke(household, revoked.id());
        UUID ann = TestOwner.createPerson(jdbc, "ann@example.com", "Ann");
        UUID annsHousehold = TestOwner.householdOf(jdbc, ann);
        TestHousehold.run(
                annsHousehold, () -> invites.create(annsHousehold, ann, Role.MEMBER, null));

        assertThat(invites.pending(household))
                .singleElement()
                .satisfies(
                        invite -> {
                            assertThat(invite.id()).isEqualTo(open.id());
                            assertThat(invite.role()).isEqualTo(Role.MEMBER);
                            assertThat(invite.name()).isEqualTo("Sam");
                            assertThat(invite.expiresAt())
                                    .isEqualTo(FixedClock.NOW.plus(Duration.ofDays(3)));
                        });
    }

    // An invite session re-checks its invite on every registration step, with no household set
    // (the session's person doesn't exist yet), so a spent invite ends the session's powers.
    @Test
    void isOpenUntilUsedRevokedOrExpired() {
        InviteService.Invitation used =
                invites.find(create(Role.MEMBER, null).token()).orElseThrow();
        InviteService.CreatedInvite revokedInvite = create(Role.MEMBER, null);
        InviteService.Invitation revoked = invites.find(revokedInvite.token()).orElseThrow();
        InviteService.Invitation open =
                invites.find(create(Role.MEMBER, null).token()).orElseThrow();
        invites.joinExisting(used, TestOwner.createPerson(jdbc, "ann@example.com", "Ann"));
        invites.revoke(household, revokedInvite.id());
        TestHousehold.leave();

        assertThat(invites.isOpen(open)).isTrue();
        assertThat(invites.isOpen(used)).isFalse();
        assertThat(invites.isOpen(revoked)).isFalse();
        assertThat(later(Duration.ofDays(3)).isOpen(open)).isFalse();
    }

    // The accept path has no household yet: it finds the invite through V38's narrow definer
    // function, as the app's role, with no household set.
    @Test
    void lookupByTokenWorksWithNoHousehold() {
        InviteService.CreatedInvite created = create(Role.MEMBER, null);
        TestHousehold.leave();

        assertThat(jdbc.sql("select current_user").query(String.class).single())
                .isEqualTo("rankedfinance_app");
        assertThat(jdbc.sql("select count(*) from invitations").query(Long.class).single())
                .isZero();
        assertThat(invites.find(created.token()))
                .hasValueSatisfying(
                        invitation -> {
                            assertThat(invitation.id()).isEqualTo(created.id());
                            assertThat(invitation.householdId()).isEqualTo(household);
                            assertThat(invitation.role()).isEqualTo(Role.MEMBER);
                        });
        assertThat(invites.find("not-a-token")).isEmpty();
        assertThat(invites.find("")).isEmpty();
    }

    private InviteService.CreatedInvite create(Role role, String name) {
        return TestHousehold.call(household, () -> invites.create(household, admin, role, name));
    }

    private UUID joinAsNewPerson(InviteService.Invitation invitation, String email) {
        return TestHousehold.call(
                invitation.householdId(),
                () ->
                        transactions.execute(
                                status -> invites.joinAsNewPerson(invitation, email, "Cat")));
    }

    /** The same service, with the clock moved forward. */
    private InviteService later(Duration by) {
        return new InviteService(
                repository,
                users,
                memberships,
                households,
                transactions,
                Clock.offset(clock, by),
                java.util.List.of("https://money.example.com"));
    }

    private static byte[] sha256(String token) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
    }
}
