package com.rankedfinance.households;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asMember;
import static com.rankedfinance.TestOwner.inHousehold;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.AccountSource;
import com.rankedfinance.accounts.NewLinkedAccount;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.common.Visibility;
import com.rankedfinance.sync.ConnectionRepository;
import com.rankedfinance.sync.ConnectionSyncer;
import com.rankedfinance.sync.FakeDataProvider;
import com.rankedfinance.sync.ProviderAccount;
import com.rankedfinance.sync.SyncOutcome;
import com.rankedfinance.sync.TokenCipher;
import com.rankedfinance.user.AboutYou;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * The people in a household (spec, Roles and Leaving and removal): roles, removal, leaving, and
 * deleting the household. Runs as the app's role under row-level security, with Plaid faked at
 * {@code DataProvider}. The clock is frozen at 2026-11-28T04:30Z and the household lives in Los
 * Angeles, so "today" is 2026-11-27.
 */
@SpringBootTest(properties = "app.encryption.key=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=")
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class, PeopleServiceTest.Config.class})
class PeopleServiceTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 27);
    static final String PAT_EMAIL = "pat@example.com";

    @TestConfiguration
    static class Config {
        @Bean
        FakeDataProvider fakeDataProvider() {
            return new FakeDataProvider();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired FakeDataProvider fake;
    @Autowired AccountRepository accounts;
    @Autowired ConnectionRepository connections;
    @Autowired MembershipRepository memberships;
    @Autowired HouseholdRepository households;
    @Autowired UserRepository users;
    @Autowired TokenCipher cipher;
    @Autowired ConnectionSyncer syncer;
    @Autowired HouseholdComparison comparison;

    /** Ann is the household's admin; Pat is a member, and admin of a household of their own. */
    UUID ann;

    UUID household;
    UUID pat;
    UUID patsOwn;
    RequestPostProcessor asAnn;
    RequestPostProcessor asPat;

    @BeforeEach
    void setUp() {
        fake.reset();
        ann = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, ann);
        households.rename(household, "The Lake House");
        households.setTimeZone(household, "America/Los_Angeles");
        pat = TestOwner.createPerson(jdbc, PAT_EMAIL, "Pat");
        patsOwn = TestOwner.householdOf(jdbc, pat);
        memberships.add(household, pat, Role.MEMBER);
        users.setCurrentHousehold(pat, household);
        TestHousehold.enter(household);
        asAnn = asAdmin(ann, TestOwner.EMAIL);
        asPat = asMember(pat, PAT_EMAIL);
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    // --- Requests ---

    private ResultActions send(
            RequestPostProcessor who, MockHttpServletRequestBuilder request, String body)
            throws Exception {
        return mvc.perform(
                request.with(who)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    private ResultActions setRole(RequestPostProcessor who, UUID person, String role)
            throws Exception {
        return send(
                who, patch("/api/v1/household/people/" + person), "{\"role\":\"" + role + "\"}");
    }

    private ResultActions remove(RequestPostProcessor who, UUID person) throws Exception {
        return send(who, delete("/api/v1/household/people/" + person), "");
    }

    private ResultActions leave(RequestPostProcessor who, String body) throws Exception {
        return send(who, post("/api/v1/household/leave"), body);
    }

    private ResultActions deleteHousehold(RequestPostProcessor who, String name) throws Exception {
        return send(who, delete("/api/v1/household"), "{\"confirmName\":\"" + name + "\"}");
    }

    // --- Data ---

    private UUID cash(UUID inHousehold, UUID owner, String name, String visibility) {
        return TestHousehold.call(
                inHousehold,
                () -> {
                    UUID id =
                            accounts.insertManual(
                                    inHousehold,
                                    owner,
                                    new NewManualAccount(
                                            name,
                                            null,
                                            null,
                                            AccountKind.CASH,
                                            "USD",
                                            null,
                                            null,
                                            UpdateReminder.MONTHLY,
                                            null,
                                            visibility));
                    accounts.upsertSnapshot(
                            inHousehold, id, LocalDate.of(2026, 10, 1), new BigDecimal("80.00"));
                    accounts.upsertSnapshot(inHousehold, id, TODAY, new BigDecimal("100.00"));
                    return id;
                });
    }

    private UUID connection(UUID linker, String secret, String defaultVisibility) {
        return connections.insert(
                household,
                linker,
                "plaid",
                "item-" + UUID.randomUUID(),
                "ins_1",
                "Test Bank",
                null,
                cipher.encrypt(secret),
                defaultVisibility);
    }

    private UUID linked(UUID connectionId, UUID owner, String visibility, String name) {
        UUID id =
                accounts.insertLinked(
                        household,
                        owner,
                        visibility,
                        new NewLinkedAccount(
                                connectionId,
                                "acc-" + UUID.randomUUID(),
                                name,
                                "Test Bank",
                                "0000",
                                "depository",
                                "checking",
                                AccountKind.CASH,
                                true,
                                "USD",
                                null,
                                null,
                                null,
                                null,
                                null,
                                null));
        accounts.upsertSnapshot(household, id, TODAY, new BigDecimal("110.00"));
        return id;
    }

    private void transaction(UUID inHousehold, UUID accountId, LocalDate date, String amount) {
        UUID id = UUID.randomUUID();
        TestHousehold.run(
                inHousehold,
                () ->
                        jdbc.sql(
                                        """
                                        insert into transactions (id, household_id, account_id,
                                          provider_transaction_id, date, amount, currency,
                                          pending, description)
                                        values (:id, :h, :a, :p, :date, :amount, 'USD', false, 'x')
                                        """)
                                .param("id", id)
                                .param("h", inHousehold)
                                .param("a", accountId)
                                .param("p", id.toString())
                                .param("date", date)
                                .param("amount", new BigDecimal(amount))
                                .update());
    }

    private int rows(UUID inHousehold, String table) {
        return TestHousehold.call(
                inHousehold,
                () ->
                        jdbc.sql("select count(*) from " + table + " where household_id = :h")
                                .param("h", inHousehold)
                                .query(Integer.class)
                                .single());
    }

    private int rowsOf(UUID inHousehold, String table, UUID accountId) {
        return TestHousehold.call(
                inHousehold,
                () ->
                        jdbc.sql(
                                        "select count(*) from "
                                                + table
                                                + " where household_id = :h and account_id = :a")
                                .param("h", inHousehold)
                                .param("a", accountId)
                                .query(Integer.class)
                                .single());
    }

    private Account account(UUID inHousehold, UUID id) {
        return TestHousehold.call(inHousehold, () -> accounts.findForJob(inHousehold, id))
                .orElse(null);
    }

    // --- Roles ---

    @Test
    void lastAdminCannotBeDemotedOrRemoved() throws Exception {
        setRole(asAnn, ann, "member")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("last_admin"));
        remove(asAnn, ann)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("last_admin"));
        assertThat(memberships.role(household, ann)).contains(Role.ADMIN);

        // Only an admin changes roles.
        setRole(asPat, pat, "admin").andExpect(status().isForbidden());
        assertThat(memberships.role(household, pat)).contains(Role.MEMBER);

        // With a second admin, the first may step down.
        setRole(asAnn, pat, "admin").andExpect(status().isNoContent());
        setRole(asAnn, ann, "guest").andExpect(status().isNoContent());
        assertThat(memberships.role(household, ann)).contains(Role.GUEST);
        assertThat(memberships.role(household, pat)).contains(Role.ADMIN);
    }

    @Test
    void changingARoleChecksTheRoleAndThePerson() throws Exception {
        setRole(asAnn, pat, "owner")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("role"));
        setRole(asAnn, UUID.randomUUID(), "member").andExpect(status().isNotFound());
        UUID stranger = TestOwner.createPerson(jdbc, "sam@example.com", "Sam");
        setRole(asAnn, stranger, "member").andExpect(status().isNotFound());
        remove(asAnn, stranger).andExpect(status().isNotFound());
        assertThat(memberships.role(household, stranger)).isEmpty();
    }

    @Test
    void lastAdminCannotLeaveWithOthersPresent() throws Exception {
        leave(asAnn, "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("last_admin"));
        assertThat(memberships.role(household, ann)).contains(Role.ADMIN);

        // Alone, the last admin deletes the household instead of leaving it without an admin.
        leave(asPat, "{}").andExpect(status().isNoContent());
        leave(asAnn, "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("last_admin"));
        assertThat(memberships.members(household)).hasSize(1);
    }

    // --- Removal and leaving ---

    @Test
    void removalKeepsSharedAccountsUnderTheAdmin() throws Exception {
        UUID joint = cash(household, pat, "Joint", Visibility.SHARED);
        UUID bank = connection(pat, "access-sandbox-pat", Visibility.SHARED);
        UUID checking = linked(bank, pat, Visibility.SHARED, "Pat Checking");

        remove(asAnn, pat).andExpect(status().isNoContent());

        assertThat(memberships.role(household, pat)).isEmpty();
        assertThat(account(household, joint).ownerUserId()).isEqualTo(ann);
        assertThat(account(household, joint).visibility()).isEqualTo(Visibility.SHARED);
        assertThat(account(household, checking).ownerUserId()).isEqualTo(ann);
        // The bank stays with the household, linked now by the admin, so accounts a later sync
        // brings in have an owner who is still here.
        assertThat(connections.findById(household, bank).orElseThrow().linkedByUserId())
                .isEqualTo(ann);
        assertThat(connections.findById(household, bank).orElseThrow().status())
                .isEqualTo("active");
        assertThat(fake.disconnected).isEmpty();
        // Pat's login and other household are untouched.
        assertThat(users.findById(pat)).isPresent();
        assertThat(memberships.role(patsOwn, pat)).contains(Role.ADMIN);
    }

    @Test
    void leaveHandsSharedAccountsToTheAdminWhoJoinedFirst() throws Exception {
        UUID sam = TestOwner.addMember(jdbc, household, "sam@example.com", "Sam");
        memberships.setRole(household, sam, Role.ADMIN);
        UUID joint = cash(household, pat, "Joint", Visibility.SHARED);
        UUID bank = connection(pat, "access-sandbox-pat", Visibility.SHARED);
        UUID checking = linked(bank, pat, Visibility.SHARED, "Pat Checking");

        leave(asPat, "{}").andExpect(status().isNoContent());

        assertThat(account(household, checking).ownerUserId()).isEqualTo(ann);

        assertThat(account(household, joint).ownerUserId()).isEqualTo(ann);
        assertThat(connections.findById(household, bank).orElseThrow().linkedByUserId())
                .isEqualTo(ann);
        assertThat(memberships.role(household, pat)).isEmpty();
        // Pat's session moves to their other household.
        assertThat(users.currentHouseholdId(pat)).contains(patsOwn);
    }

    // --- Private accounts go with their owner (Dec 23, 2026) ---

    @Test
    void leavingMovesPrivateAccountsToANewOwnHousehold() throws Exception {
        jdbc.sql("update households set home_currency = 'CAD' where id = :h")
                .param("h", household)
                .update();
        UUID joint = cash(household, pat, "Joint", Visibility.SHARED);
        UUID stash = cash(household, pat, "Stash", Visibility.PRIVATE);
        transaction(household, stash, LocalDate.of(2026, 10, 5), "-20.00");
        // A bank with only Pat's private accounts on it: it stays linked, by Pat.
        UUID privateBank = connection(pat, "access-sandbox-private", Visibility.PRIVATE);
        UUID privateChecking = linked(privateBank, pat, Visibility.PRIVATE, "Pat Private");
        String privateProviderId = account(household, privateChecking).providerAccountId();
        // A bank with a shared account and a private one: the bank and the shared one stay with
        // the household; the private one goes with Pat.
        UUID mixedBank = connection(pat, "access-sandbox-mixed", Visibility.SHARED);
        UUID mixedShared = linked(mixedBank, pat, Visibility.SHARED, "Mixed Shared");
        UUID mixedPrivate = linked(mixedBank, pat, Visibility.PRIVATE, "Mixed Private");
        String mixedPrivateProviderId = account(household, mixedPrivate).providerAccountId();
        UUID stashAddedBy = account(household, stash).addedByUserId();

        leave(asPat, "{}").andExpect(status().isNoContent());

        UUID own = newHouseholdOf(pat);
        var created = households.find(own).orElseThrow();
        assertThat(created.name()).isEqualTo("Pat's household");
        assertThat(created.homeCurrency()).isEqualTo("CAD");
        assertThat(created.timeZone()).hasToString("America/Los_Angeles");
        assertThat(memberships.role(own, pat)).contains(Role.ADMIN);
        assertThat(memberships.members(own)).hasSize(1);
        assertThat(users.currentHouseholdId(pat)).contains(own);
        assertThat(memberships.role(household, pat)).isEmpty();

        for (UUID id : List.of(stash, privateChecking, mixedPrivate)) {
            assertThat(account(household, id)).isNull();
            Account moved = account(own, id);
            assertThat(moved.ownerUserId()).isEqualTo(pat);
            // Alone in a household of their own, private would hide them from its totals.
            assertThat(moved.visibility()).isEqualTo(Visibility.SHARED);
        }
        assertThat(account(own, stash).addedByUserId()).isEqualTo(stashAddedBy);
        assertThat(rowsOf(own, "transactions", stash)).isEqualTo(1);
        assertThat(rowsOf(own, "balance_snapshots", stash)).isEqualTo(2);
        assertThat(account(household, joint).ownerUserId()).isEqualTo(ann);
        assertThat(account(household, mixedShared).ownerUserId()).isEqualTo(ann);

        // Nothing is removed at Plaid or remembered as deleted; the banks stay where they were
        // linked, the private-only one still Pat's, so it brings no new accounts here.
        assertThat(fake.disconnected).isEmpty();
        assertThat(connections.findById(household, privateBank).orElseThrow().status())
                .isEqualTo("active");
        assertThat(connections.findById(household, privateBank).orElseThrow().linkedByUserId())
                .isEqualTo(pat);
        assertThat(connections.findById(household, mixedBank).orElseThrow().linkedByUserId())
                .isEqualTo(ann);
        assertThat(accounts.isTombstoned(household, mixedBank, mixedPrivateProviderId)).isFalse();

        // The moved accounts keep syncing through their banks.
        fake.accounts = List.of(providerAccount(privateProviderId, "Pat Private", "130.00"));
        assertThat(syncer.sync(household, privateBank)).isEqualTo(SyncOutcome.SYNCED);
        assertThat(account(own, privateChecking).balance()).isEqualByComparingTo("130.00");
        fake.accounts = List.of(providerAccount(mixedPrivateProviderId, "Mixed Private", "140.00"));
        assertThat(syncer.sync(household, mixedBank)).isEqualTo(SyncOutcome.SYNCED);
        assertThat(account(own, mixedPrivate).balance()).isEqualByComparingTo("140.00");
    }

    @Test
    void removalMovesPrivateAccountsToTheirOwnHousehold() throws Exception {
        UUID joint = cash(household, pat, "Joint", Visibility.SHARED);
        UUID stash = cash(household, pat, "Stash", Visibility.PRIVATE);
        transaction(household, stash, LocalDate.of(2026, 10, 5), "-20.00");
        UUID privateBank = connection(pat, "access-sandbox-private", Visibility.PRIVATE);
        UUID privateChecking = linked(privateBank, pat, Visibility.PRIVATE, "Pat Private");
        // Plaid being down doesn't matter: nothing is removed there.
        fake.disconnectFailure =
                new com.rankedfinance.sync.ProviderException(
                        com.rankedfinance.sync.ProviderException.Kind.UNAVAILABLE);

        remove(asAnn, pat).andExpect(status().isNoContent());

        UUID own = newHouseholdOf(pat);
        assertThat(households.find(own).orElseThrow().name()).isEqualTo("Pat's household");
        assertThat(memberships.role(own, pat)).contains(Role.ADMIN);
        assertThat(memberships.role(household, pat)).isEmpty();
        assertThat(memberships.role(patsOwn, pat)).contains(Role.ADMIN);
        // Pat was working in the household they were removed from: they land in the new one.
        assertThat(users.currentHouseholdId(pat)).contains(own);
        assertThat(account(household, stash)).isNull();
        assertThat(account(own, stash).ownerUserId()).isEqualTo(pat);
        assertThat(account(own, stash).visibility()).isEqualTo(Visibility.SHARED);
        assertThat(rowsOf(own, "transactions", stash)).isEqualTo(1);
        assertThat(account(own, privateChecking).ownerUserId()).isEqualTo(pat);
        assertThat(account(household, joint).ownerUserId()).isEqualTo(ann);
        assertThat(fake.disconnected).isEmpty();
        assertThat(connections.findById(household, privateBank).orElseThrow().linkedByUserId())
                .isEqualTo(pat);
    }

    @Test
    void demotionToGuestMovesPrivateAccounts() throws Exception {
        UUID joint = cash(household, pat, "Joint", Visibility.SHARED);
        UUID stash = cash(household, pat, "Stash", Visibility.PRIVATE);
        transaction(household, stash, LocalDate.of(2026, 10, 5), "-20.00");
        String history = netWorthHistory();

        setRole(asAnn, pat, "guest").andExpect(status().isNoContent());

        assertThat(memberships.role(household, pat)).contains(Role.GUEST);
        UUID own = newHouseholdOf(pat);
        assertThat(households.find(own).orElseThrow().name()).isEqualTo("Pat's household");
        assertThat(memberships.role(own, pat)).contains(Role.ADMIN);
        assertThat(account(household, stash)).isNull();
        Account moved = account(own, stash);
        assertThat(moved.ownerUserId()).isEqualTo(pat);
        assertThat(moved.visibility()).isEqualTo(Visibility.SHARED);
        assertThat(rowsOf(own, "transactions", stash)).isEqualTo(1);
        // Shared accounts stay where they are; Pat stays in the household, as a guest, working
        // in it as before.
        assertThat(account(household, joint).ownerUserId()).isEqualTo(pat);
        assertThat(users.currentHouseholdId(pat)).contains(household);
        assertThat(netWorthHistory()).isEqualTo(history);

        // Already a guest, and back to member: no more households.
        setRole(asAnn, pat, "guest").andExpect(status().isNoContent());
        setRole(asAnn, pat, "member").andExpect(status().isNoContent());
        assertThat(memberships.householdsOf(pat)).hasSize(3);
    }

    @Test
    void noPrivateAccountsNoNewHousehold() throws Exception {
        UUID sam = TestOwner.addMember(jdbc, household, "sam@example.com", "Sam");
        cash(household, sam, "Sam's", Visibility.SHARED);
        setRole(asAnn, sam, "guest").andExpect(status().isNoContent());
        assertThat(memberships.householdsOf(sam)).hasSize(1);
        remove(asAnn, sam).andExpect(status().isNoContent());
        assertThat(memberships.householdsOf(sam)).isEmpty();

        cash(household, pat, "Joint", Visibility.SHARED);
        leave(asPat, "{}").andExpect(status().isNoContent());
        assertThat(memberships.householdsOf(pat))
                .extracting(MembershipRepository.Membership::householdId)
                .containsExactly(patsOwn);
        assertThat(users.currentHouseholdId(pat)).contains(patsOwn);
    }

    @Test
    void movePrivateToStillWins() throws Exception {
        UUID stash = cash(household, pat, "Stash", Visibility.PRIVATE);

        leave(asPat, "{\"movePrivateTo\":\"" + patsOwn + "\"}").andExpect(status().isNoContent());

        assertThat(memberships.householdsOf(pat))
                .extracting(MembershipRepository.Membership::householdId)
                .containsExactly(patsOwn);
        assertThat(account(patsOwn, stash).ownerUserId()).isEqualTo(pat);
        // An existing household may have other people in it: the accounts stay private there.
        assertThat(account(patsOwn, stash).visibility()).isEqualTo(Visibility.PRIVATE);
        assertThat(users.currentHouseholdId(pat)).contains(patsOwn);
    }

    // The new household is the person's alone, so the accounts that moved count in its net worth
    // (the controller's ruling, Dec 23, 2026); the household left behind is unchanged.
    @Test
    void aNewOwnHouseholdsNetWorthCountsTheMovedAccounts() throws Exception {
        cash(household, pat, "Stash", Visibility.PRIVATE);
        String annNetWorth =
                mvc.perform(get("/api/v1/net-worth").with(asAnn))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        leave(asPat, "{}").andExpect(status().isNoContent());

        UUID own = newHouseholdOf(pat);
        mvc.perform(get("/api/v1/net-worth").with(asPat).with(inHousehold(own)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value("100.00"));
        mvc.perform(get("/api/v1/net-worth").with(asAnn))
                .andExpect(status().isOk())
                .andExpect(content().json(annNetWorth));
    }

    // A guest made so before Dec 23, 2026 kept their private accounts; leaving still takes them.
    @Test
    void guestWithPrivateAccountsCanStillLeave() throws Exception {
        UUID stash = cash(household, pat, "Stash", Visibility.PRIVATE);
        memberships.setRole(household, pat, Role.GUEST);

        leave(TestOwner.asGuest(pat, PAT_EMAIL), "{}").andExpect(status().isNoContent());

        UUID own = newHouseholdOf(pat);
        assertThat(account(own, stash).ownerUserId()).isEqualTo(pat);
        assertThat(memberships.role(household, pat)).isEmpty();
    }

    // A private home and its private loan move together, whichever way the person goes, and stay
    // linked in the new household.
    @ParameterizedTest
    @ValueSource(strings = {"leave", "removal", "demotion"})
    void privateHomeAndItsLoanMoveTogether(String how) throws Exception {
        UUID loan = account(household, pat, "Mortgage", AccountKind.DEBT, Visibility.PRIVATE);
        UUID home = account(household, pat, "Cabin", AccountKind.PROPERTY, Visibility.PRIVATE);
        TestHousehold.run(household, () -> accounts.setLinkedLoan(household, home, loan));

        switch (how) {
            case "leave" -> leave(asPat, "{}").andExpect(status().isNoContent());
            case "removal" -> remove(asAnn, pat).andExpect(status().isNoContent());
            default -> setRole(asAnn, pat, "guest").andExpect(status().isNoContent());
        }

        UUID own = newHouseholdOf(pat);
        assertThat(account(household, home)).isNull();
        assertThat(account(household, loan)).isNull();
        assertThat(account(own, loan).ownerUserId()).isEqualTo(pat);
        // Read as Pat: only the owner sees a private loan named on their home.
        Account movedHome =
                TestHousehold.call(own, () -> accounts.findById(own, pat, home)).orElseThrow();
        assertThat(movedHome.linkedLoanId()).isEqualTo(loan);
    }

    // A private home on a shared loan: the loan stays with the household, the home goes with its
    // owner, no longer linked. Moving the home alone, from Account detail, is still refused.
    @Test
    void privateHomeLinkedToSharedLoanMovesUnlinked() throws Exception {
        UUID loan = account(household, pat, "Mortgage", AccountKind.DEBT, Visibility.SHARED);
        UUID home = account(household, pat, "Cabin", AccountKind.PROPERTY, Visibility.PRIVATE);
        TestHousehold.run(household, () -> accounts.setLinkedLoan(household, home, loan));

        send(
                        asPat,
                        post("/api/v1/accounts/" + home + "/move"),
                        "{\"householdId\":\"" + patsOwn + "\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("account_in_use"));
        send(
                        asPat,
                        post("/api/v1/accounts/" + loan + "/move"),
                        "{\"householdId\":\"" + patsOwn + "\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("account_in_use"));

        leave(asPat, "{}").andExpect(status().isNoContent());

        UUID own = newHouseholdOf(pat);
        Account moved = account(own, home);
        assertThat(moved.ownerUserId()).isEqualTo(pat);
        // The column itself, not just what a viewer sees.
        assertThat(
                        TestHousehold.call(
                                own,
                                () ->
                                        jdbc.sql(
                                                        "select linked_loan_id from accounts"
                                                                + " where id = :id")
                                                .param("id", home)
                                                .query(UUID.class)
                                                .optional()))
                .isEmpty();
        assertThat(account(household, loan).ownerUserId()).isEqualTo(ann);
        assertThat(account(household, loan).visibility()).isEqualTo(Visibility.SHARED);
    }

    private UUID account(
            UUID inHousehold, UUID owner, String name, AccountKind kind, String visibility) {
        return TestHousehold.call(
                inHousehold,
                () -> {
                    UUID id =
                            accounts.insertManual(
                                    inHousehold,
                                    owner,
                                    new NewManualAccount(
                                            name,
                                            null,
                                            null,
                                            kind,
                                            "USD",
                                            null,
                                            null,
                                            UpdateReminder.MONTHLY,
                                            kind == AccountKind.DEBT
                                                    ? com.rankedfinance.accounts.DebtType.MORTGAGE
                                                    : null,
                                            visibility));
                    accounts.upsertSnapshot(inHousehold, id, TODAY, new BigDecimal("1000.00"));
                    return id;
                });
    }

    // A refused move fails the whole change, with the move's 409, and changes nothing.
    @Test
    void refusedMoveChangesNothing() throws Exception {
        UUID stash = cash(household, pat, "Stash", Visibility.PRIVATE);
        TestHousehold.run(
                household,
                () ->
                        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                                .param("id", stash)
                                .update());

        leave(asPat, "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("account_in_use"));
        remove(asAnn, pat)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("account_in_use"));
        setRole(asAnn, pat, "guest")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("account_in_use"));

        assertThat(memberships.role(household, pat)).contains(Role.MEMBER);
        assertThat(memberships.householdsOf(pat)).hasSize(2);
        assertThat(account(household, stash)).isNotNull();
    }

    /** The one household the person belongs to other than the two from setUp. */
    private UUID newHouseholdOf(UUID person) {
        List<UUID> others =
                memberships.householdsOf(person).stream()
                        .map(MembershipRepository.Membership::householdId)
                        .filter(h -> !h.equals(household) && !h.equals(patsOwn))
                        .toList();
        assertThat(others).hasSize(1);
        return others.getFirst();
    }

    @Test
    void leaveCanMovePrivateAccountsToAnotherHousehold() throws Exception {
        UUID hidden = cash(household, pat, "Stash", Visibility.PRIVATE);
        transaction(household, hidden, LocalDate.of(2026, 10, 5), "-20.00");
        UUID joint = cash(household, pat, "Joint", Visibility.SHARED);
        MockHttpSession session = new MockHttpSession();

        // Only another household of theirs.
        leave(asPat, "{\"movePrivateTo\":\"" + household + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("movePrivateTo"));
        UUID stranger = TestOwner.createPerson(jdbc, "sam@example.com", "Sam");
        leave(asPat, "{\"movePrivateTo\":\"" + TestOwner.householdOf(jdbc, stranger) + "\"}")
                .andExpect(status().isNotFound());
        assertThat(memberships.role(household, pat)).contains(Role.MEMBER);
        assertThat(account(household, hidden)).isNotNull();

        mvc.perform(
                        post("/api/v1/household/leave")
                                .session(session)
                                .with(asPat)
                                .with(inHousehold(household))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"movePrivateTo\":\"" + patsOwn + "\"}"))
                .andExpect(status().isNoContent());

        assertThat(account(household, hidden)).isNull();
        Account moved = account(patsOwn, hidden);
        assertThat(moved.ownerUserId()).isEqualTo(pat);
        assertThat(moved.visibility()).isEqualTo(Visibility.PRIVATE);
        assertThat(rowsOf(patsOwn, "transactions", hidden)).isEqualTo(1);
        assertThat(rowsOf(patsOwn, "balance_snapshots", hidden)).isEqualTo(2);
        assertThat(account(household, joint).ownerUserId()).isEqualTo(ann);
        assertThat(memberships.role(household, pat)).isEmpty();
        // The session goes where the accounts went, with no 403 first.
        mvc.perform(get("/api/v1/me").session(session).with(asPat))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.household.id").value(patsOwn.toString()));
    }

    // A bank whose accounts all moved with the person who leaves stays theirs: the household
    // never sees it, nor the accounts it lists later; the moved accounts keep syncing.
    @Test
    void leaveWithMoveKeepsThePrivateBankOutOfTheHousehold() throws Exception {
        UUID bank = connection(pat, "access-sandbox-private", Visibility.PRIVATE);
        UUID hidden = linked(bank, pat, Visibility.PRIVATE, "Pat Private");
        String hiddenProviderId = account(household, hidden).providerAccountId();

        leave(asPat, "{\"movePrivateTo\":\"" + patsOwn + "\"}").andExpect(status().isNoContent());

        assertThat(fake.disconnected).isEmpty();
        assertThat(connections.findById(household, bank).orElseThrow().linkedByUserId())
                .isEqualTo(pat);
        mvc.perform(get("/api/v1/connections").with(asAnn))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.connections.length()").value(0));

        // The bank now lists a new account too.
        fake.accounts =
                List.of(
                        providerAccount(hiddenProviderId, "Pat Private", "130.00"),
                        providerAccount("acc-new", "Pat New Savings", "900.00"));
        assertThat(syncer.sync(household, bank)).isEqualTo(SyncOutcome.SYNCED);

        assertThat(rows(household, "accounts")).isZero();
        assertThat(rows(household, "balance_snapshots")).isZero();
        Account moved = account(patsOwn, hidden);
        assertThat(moved.balance()).isEqualByComparingTo("130.00");
        assertThat(moved.ownerUserId()).isEqualTo(pat);
        mvc.perform(get("/api/v1/accounts").with(asAnn))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    private static ProviderAccount providerAccount(String id, String name, String balance) {
        return new ProviderAccount(
                id,
                name,
                "depository",
                "savings",
                AccountKind.CASH,
                true,
                "0000",
                "USD",
                new BigDecimal(balance),
                null,
                null,
                null,
                null,
                null);
    }

    @Test
    void removalLeavesNetWorthAndRankHistoryUnchanged() throws Exception {
        UUID joint = cash(household, pat, "Joint", Visibility.SHARED);
        cash(household, pat, "Stash", Visibility.PRIVATE);
        cash(household, ann, "Ann's", Visibility.SHARED);
        for (int i = 1; i <= 3; i++) {
            jdbc.sql(
                            "insert into rank_days (household_id, date, statuses, skipped)"
                                    + " values (:h, :date, '{\"iron\": \"met\"}', false)")
                    .param("h", household)
                    .param("date", TODAY.minusDays(i))
                    .update();
        }
        jdbc.sql(
                        "insert into rank_history (id, household_id, date, rank, kind)"
                                + " values (:id, :h, :date, 'iron', 'earned')")
                .param("id", UUID.randomUUID())
                .param("h", household)
                .param("date", TODAY.minusDays(3))
                .update();
        String history = netWorthHistory();
        List<Map<String, Object>> rankDays = pastRows("rank_days");
        List<Map<String, Object>> rankHistory = pastRows("rank_history");

        remove(asAnn, pat).andExpect(status().isNoContent());

        assertThat(netWorthHistory()).isEqualTo(history);
        assertThat(pastRows("rank_days")).isEqualTo(rankDays);
        assertThat(pastRows("rank_history")).isEqualTo(rankHistory);
        assertThat(rowsOf(household, "balance_snapshots", joint)).isEqualTo(2);
    }

    private String netWorthHistory() throws Exception {
        return mvc.perform(get("/api/v1/net-worth/history?range=1y").with(asAnn))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private List<Map<String, Object>> pastRows(String table) {
        return jdbc.sql(
                        "select * from "
                                + table
                                + " where household_id = :h and date < :today order by date")
                .param("h", household)
                .param("today", TODAY)
                .query()
                .listOfRows();
    }

    @Test
    void formerMemberLabelOnLinkedBy() throws Exception {
        UUID joint = cash(household, pat, "Joint", Visibility.SHARED);
        mvc.perform(get("/api/v1/accounts/" + joint).with(asAnn))
                .andExpect(jsonPath("$.owner.id").value(pat.toString()))
                .andExpect(jsonPath("$.owner.displayName").value("Pat"))
                .andExpect(jsonPath("$.owner.formerMember").value(false));

        // Leaving and removal hand shared accounts to an admin, so the label is the fallback for
        // an owner who isn't a member by any other path (here, a membership ended by hand). Their
        // name and id aren't shown.
        memberships.remove(household, pat);

        mvc.perform(get("/api/v1/accounts/" + joint).with(asAnn))
                .andExpect(jsonPath("$.owner.id").doesNotExist())
                .andExpect(jsonPath("$.owner.displayName").doesNotExist())
                .andExpect(jsonPath("$.owner.formerMember").value(true));
    }

    // --- Who added an account (Dec 23, 2026) ---

    // Leaving hands Pat's shared accounts (and bank) to Ann, but they were still added by Pat.
    @Test
    void addedBySurvivesHandover() throws Exception {
        UUID joint = cash(household, pat, "Joint", Visibility.SHARED);
        UUID bank = connection(pat, "access-sandbox-pat", Visibility.SHARED);
        UUID checking = linked(bank, pat, Visibility.SHARED, "Pat Checking");

        leave(asPat, "{}").andExpect(status().isNoContent());

        for (UUID id : List.of(joint, checking)) {
            assertThat(account(household, id).ownerUserId()).isEqualTo(ann);
            assertThat(account(household, id).addedByUserId()).isEqualTo(pat);
        }
    }

    // After the handover the owner is Ann, by name; the person who added it is a former member,
    // and their name stays out of the response.
    @Test
    void addedByShowsFormerMember() throws Exception {
        UUID joint = cash(household, pat, "Joint", Visibility.SHARED);
        mvc.perform(get("/api/v1/accounts/" + joint).with(asAnn))
                .andExpect(jsonPath("$.addedBy.id").value(pat.toString()))
                .andExpect(jsonPath("$.addedBy.displayName").value("Pat"))
                .andExpect(jsonPath("$.addedBy.formerMember").value(false));

        remove(asAnn, pat).andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/accounts/" + joint).with(asAnn))
                .andExpect(jsonPath("$.owner.id").value(ann.toString()))
                .andExpect(jsonPath("$.owner.formerMember").value(false))
                // No id for someone no longer in the household: it would name a person outside it.
                .andExpect(jsonPath("$.addedBy.id").doesNotExist())
                .andExpect(jsonPath("$.addedBy.displayName").doesNotExist())
                .andExpect(jsonPath("$.addedBy.formerMember").value(true));
        mvc.perform(get("/api/v1/accounts").with(asAnn))
                .andExpect(
                        jsonPath("$[?(@.id == '" + joint + "')].addedBy.formerMember").value(true))
                .andExpect(
                        jsonPath("$[?(@.id == '" + joint + "')].addedBy.id")
                                .value(org.hamcrest.Matchers.contains((Object) null)));
    }

    // --- Profile photos (Task 1b): the people list and accounts say who has one ---

    private void givePhoto(UUID person) {
        jdbc.sql(
                        """
                        insert into user_photos (user_id, content_type, bytes)
                        values (:id, 'image/png', :bytes)
                        """)
                .param("id", person)
                .param("bytes", new byte[] {(byte) 0x89, 'P', 'N', 'G'})
                .update();
    }

    @Test
    void peopleAndAccountPeopleReportHasPhoto() throws Exception {
        UUID joint = cash(household, pat, "Joint", Visibility.SHARED);
        givePhoto(pat);
        // The photo's ETag value: updated_at in microseconds since the epoch.
        String version =
                jdbc.sql(
                                """
                                select (extract(epoch from updated_at) * 1000000)::bigint::text
                                from user_photos where user_id = :id
                                """)
                        .param("id", pat)
                        .query(String.class)
                        .single();

        mvc.perform(get("/api/v1/household").with(asAnn))
                .andExpect(jsonPath("$.people[0].id").value(ann.toString()))
                .andExpect(jsonPath("$.people[0].hasPhoto").value(false))
                .andExpect(
                        jsonPath("$.people[0].photoVersion")
                                .value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.people[1].id").value(pat.toString()))
                .andExpect(jsonPath("$.people[1].hasPhoto").value(true))
                .andExpect(jsonPath("$.people[1].photoVersion").value(version));
        mvc.perform(get("/api/v1/accounts/" + joint).with(asAnn))
                .andExpect(jsonPath("$.owner.hasPhoto").value(true))
                .andExpect(jsonPath("$.owner.photoVersion").value(version))
                .andExpect(jsonPath("$.addedBy.hasPhoto").value(true))
                .andExpect(jsonPath("$.addedBy.photoVersion").value(version));
        mvc.perform(get("/api/v1/accounts").with(asAnn))
                .andExpect(
                        jsonPath("$[?(@.id == '" + joint + "')].owner.hasPhoto")
                                .value(org.hamcrest.Matchers.contains(true)))
                .andExpect(
                        jsonPath("$[?(@.id == '" + joint + "')].owner.photoVersion")
                                .value(org.hamcrest.Matchers.contains(version)));

        // Pat leaves: Ann (no photo) owns it now, and Pat, a former member, shows no photo.
        leave(asPat, "{}").andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/accounts/" + joint).with(asAnn))
                .andExpect(jsonPath("$.owner.hasPhoto").value(false))
                .andExpect(
                        jsonPath("$.owner.photoVersion").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.addedBy.formerMember").value(true))
                .andExpect(jsonPath("$.addedBy.hasPhoto").value(false))
                .andExpect(
                        jsonPath("$.addedBy.photoVersion")
                                .value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void removingYourselfIsLeaving() throws Exception {
        setRole(asAnn, pat, "admin").andExpect(status().isNoContent());
        UUID joint = cash(household, pat, "Joint", Visibility.SHARED);

        remove(asPat, pat).andExpect(status().isNoContent());

        assertThat(memberships.role(household, pat)).isEmpty();
        assertThat(account(household, joint).ownerUserId()).isEqualTo(ann);
    }

    // --- Comparison settings (spec, Everything automatic after joining) ---

    private ResultActions updateHousehold(RequestPostProcessor who, String body) throws Exception {
        return send(who, patch("/api/v1/household"), body);
    }

    private void born(UUID person, Integer year, String living) {
        users.setAboutYou(person, new AboutYou(year, null, living, null));
    }

    @Test
    void adminSetsCountry() throws Exception {
        updateHousehold(asAnn, "{\"country\":\"CA\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.country").value("CA"));

        assertThat(comparison.of(household))
                .isEqualTo(new ComparisonSettings("CA", null, null, false));
        // Anyone in the household reads it.
        send(asPat, get("/api/v1/household"), "").andExpect(jsonPath("$.country").value("CA"));
        updateHousehold(asAnn, "{\"country\":\"MX\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("country"));
        assertThat(comparison.of(household).country()).isEqualTo("CA");
    }

    @Test
    void guestCannotChangeComparisonSettings() throws Exception {
        memberships.setRole(household, pat, Role.GUEST);
        RequestPostProcessor asGuestPat = TestOwner.asGuest(pat, PAT_EMAIL);

        updateHousehold(asGuestPat, "{\"country\":\"CA\"}").andExpect(status().isForbidden());
        // Nor a member.
        memberships.setRole(household, pat, Role.MEMBER);
        updateHousehold(asPat, "{\"country\":\"CA\"}").andExpect(status().isForbidden());

        assertThat(comparison.of(household).country()).isEqualTo("US");
    }

    // The setting is gone (V47). Spring Boot's Jackson ignores unknown JSON fields (nothing in
    // application.yaml turns spring.jackson.deserialization.fail-on-unknown-properties on), so an
    // old client's PATCH still succeeds and changes nothing.
    @Test
    void householdPatchIgnoresReferenceUserId() throws Exception {
        born(ann, 1990, "alone");
        born(pat, 1980, "alone");

        updateHousehold(asAnn, "{\"referenceUserId\":\"" + ann + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.referenceUserId").doesNotExist())
                .andExpect(jsonPath("$.effectiveReferenceUserId").doesNotExist())
                .andExpect(jsonPath("$.name").value("The Lake House"))
                .andExpect(jsonPath("$.country").value("US"));

        assertThat(comparison.of(household))
                .isEqualTo(new ComparisonSettings("US", pat, "Pat", false));
    }

    @Test
    void referencePersonFollowsLeaving() throws Exception {
        UUID lee = TestOwner.addMember(jdbc, household, "lee@example.com", "Lee");
        born(ann, 1990, "partner");
        born(pat, 1970, "alone");
        born(lee, 1985, "partner");
        // Pat is the oldest; Ann and Lee both live with a partner, so a couple.
        assertThat(comparison.of(household))
                .isEqualTo(new ComparisonSettings("US", pat, "Pat", true));

        leave(asPat, "{}").andExpect(status().isNoContent());

        // Lee (1985) is now the oldest, and lives with a partner.
        assertThat(comparison.of(household))
                .isEqualTo(new ComparisonSettings("US", lee, "Lee", true));
    }

    @Test
    void referencePersonFollowsRoleAndAboutYou() throws Exception {
        born(ann, 1990, "alone");
        born(pat, 1970, "alone");
        assertThat(comparison.of(household).referenceUserId()).isEqualTo(pat);

        // A guest owns no money here, so is never the reference person.
        setRole(asAnn, pat, "guest").andExpect(status().isNoContent());
        assertThat(comparison.of(household))
                .isEqualTo(new ComparisonSettings("US", ann, "Owner", false));

        // Clearing the last birth year falls back to all U.S. households.
        born(ann, null, "alone");
        assertThat(comparison.of(household))
                .isEqualTo(new ComparisonSettings("US", null, null, false));
    }

    // Income before tax adds up the admins' and members' (spec, Debt-to-income with income
    // before tax); a guest's never counts.
    @Test
    void grossIncomeOfAdminsAndMembers() {
        UUID gil = TestOwner.addMember(jdbc, household, "gil@example.com", "Gil");
        memberships.setRole(household, gil, Role.GUEST);
        users.setAboutYou(ann, new AboutYou(null, null, null, new BigDecimal("80000.00")));
        users.setAboutYou(gil, new AboutYou(null, null, null, new BigDecimal("50000.00")));

        GrossIncome income = comparison.grossIncome(household);

        assertThat(income.total()).isEqualByComparingTo("80000.00");
        assertThat(income.includedNames()).containsExactly("Owner");
        assertThat(income.missingNames()).containsExactly("Pat");
    }

    // --- Deleting the household ---

    @Test
    void onlyMemberMayDeleteTheHousehold() throws Exception {
        deleteHousehold(asPat, "The Lake House").andExpect(status().isForbidden());
        deleteHousehold(asAnn, "The Lake House")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("conflict"));
        assertThat(households.find(household)).isPresent();

        remove(asAnn, pat).andExpect(status().isNoContent());
        MockHttpSession session = new MockHttpSession();
        mvc.perform(
                        delete("/api/v1/household")
                                .session(session)
                                .with(asAnn)
                                .with(inHousehold(household))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"confirmName\":\"The Lake House\"}"))
                .andExpect(status().isNoContent());

        assertThat(households.find(household)).isEmpty();
        // Ann has no other household: she gets "Create a household", with no 403 first.
        assertThat(users.currentHouseholdId(ann)).isEmpty();
        mvc.perform(get("/api/v1/me").session(session).with(asAnn))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.household").doesNotExist());
    }

    @Test
    void deleteHouseholdNeedsTheExactName() throws Exception {
        leave(asPat, "{}").andExpect(status().isNoContent());
        for (String wrong : List.of("the lake house", "The Lake", "")) {
            deleteHousehold(asAnn, wrong)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("validation_failed"))
                    .andExpect(jsonPath("$.errors[0].field").value("confirmName"));
        }
        assertThat(households.find(household)).isPresent();

        deleteHousehold(asAnn, "  The Lake House ").andExpect(status().isNoContent());

        assertThat(households.find(household)).isEmpty();
    }

    @Test
    void deletingTheHouseholdDeletesEveryRow() throws Exception {
        UUID bank = connection(ann, "access-sandbox-ann", Visibility.SHARED);
        UUID checking = linked(bank, ann, Visibility.SHARED, "Checking");
        transaction(household, checking, LocalDate.of(2026, 10, 5), "-20.00");
        UUID savings = cash(household, ann, "Savings", Visibility.SHARED);
        UUID stash = cash(household, pat, "Pat Stash", Visibility.PRIVATE);
        jdbc.sql(
                        "insert into rank_days (household_id, date, statuses, skipped)"
                                + " values (:h, :date, '{}', false)")
                .param("h", household)
                .param("date", TODAY.minusDays(1))
                .update();
        jdbc.sql(
                        "insert into category_rules (id, household_id, pattern, match, category_id,"
                                + " priority) select gen_random_uuid(), :h, 'COFFEE', 'contains',"
                                + " id, 0 from categories where key = 'groceries'")
                .param("h", household)
                .update();
        jdbc.sql(
                        """
                        with g as (
                          insert into tags (id, household_id, name, color)
                          values (gen_random_uuid(), :h, 'Trip', 'sky') returning id),
                        applied as (
                          insert into transaction_tags (transaction_id, tag_id, household_id, source)
                          select t.id, g.id, :h, 'user' from transactions t, g
                          where t.household_id = :h),
                        removed as (
                          insert into transaction_tag_removals (transaction_id, tag_id, household_id)
                          select t.id, g.id, :h from transactions t, g where t.household_id = :h),
                        r as (
                          insert into category_rules (id, household_id, pattern, match, priority)
                          values (gen_random_uuid(), :h, 'TAGGED', 'exact', 0) returning id)
                        insert into category_rule_tags (rule_id, tag_id, household_id)
                        select r.id, g.id, :h from r, g
                        """)
                .param("h", household)
                .update();
        jdbc.sql("insert into plan_settings (household_id) values (:h)")
                .param("h", household)
                .update();
        jdbc.sql(
                        """
                        insert into income_sources
                            (id, household_id, name, type, schedule, planned_amount, account_id,
                             earner_user_id)
                          values (gen_random_uuid(), :h, 'Pay', 'salary', 'biweekly', 100, :account,
                                  :ann);
                        insert into income_source_dismissals (household_id, match_key)
                          values (:h, 'account:PAY')
                        """)
                .param("h", household)
                .param("account", savings)
                .param("ann", ann)
                .update();
        jdbc.sql(
                        "insert into saved_reports (id, household_id, name, setup)"
                                + " values (gen_random_uuid(), :h, 'Mine', '{}'::jsonb)")
                .param("h", household)
                .update();
        // Pat's membership ended without the removal steps (say, by hand), leaving their private
        // account behind: the delete still takes it.
        memberships.remove(household, pat);
        users.setCurrentHousehold(pat, household);
        int starterRules =
                jdbc.sql("select count(*) from category_rules where household_id is null")
                        .query(Integer.class)
                        .single();

        deleteHousehold(asAnn, "The Lake House").andExpect(status().isNoContent());

        assertThat(fake.disconnected).containsExactly("access-sandbox-ann");
        for (String table :
                List.of(
                        "connections",
                        "accounts",
                        "deleted_provider_accounts",
                        "transactions",
                        "balance_snapshots",
                        "monthly_totals",
                        "transfer_suggestions",
                        "category_rules",
                        "tags",
                        "transaction_tags",
                        "transaction_tag_removals",
                        "category_rule_tags",
                        "plan_settings",
                        "plan_goals",
                        "plan_loan_routes",
                        "income_sources",
                        "income_source_dismissals",
                        "rank_days",
                        "rank_state",
                        "rank_history",
                        "saved_reports",
                        "sync_jobs",
                        "merchant_logos",
                        "invitations",
                        "household_members")) {
            assertThat(rows(household, table)).as(table).isZero();
        }
        assertThat(households.find(household)).isEmpty();
        assertThat(account(household, savings)).isNull();
        assertThat(account(household, stash)).isNull();
        assertThat(users.currentHouseholdId(pat)).isEmpty();
        assertThat(
                        jdbc.sql("select count(*) from category_rules where household_id is null")
                                .query(Integer.class)
                                .single())
                .isEqualTo(starterRules);
        // Pat's own household is untouched.
        assertThat(households.find(patsOwn)).isPresent();
    }

    // Carry from the account move: an account moved to another household keeps syncing through
    // its connection here; when this household goes, it becomes a hand-entered account there,
    // keeping its history and balance.
    @Test
    void deletingTheHouseholdKeepsAccountsMovedOutAsManual() throws Exception {
        UUID bank = connection(pat, "access-sandbox-pat", Visibility.SHARED);
        UUID checking = linked(bank, pat, Visibility.SHARED, "Pat Checking");
        transaction(household, checking, LocalDate.of(2026, 10, 5), "-20.00");
        send(
                        asPat,
                        post("/api/v1/accounts/" + checking + "/move"),
                        "{\"householdId\":\"" + patsOwn + "\"}")
                .andExpect(status().isOk());
        leave(asPat, "{}").andExpect(status().isNoContent());

        deleteHousehold(asAnn, "The Lake House").andExpect(status().isNoContent());

        assertThat(fake.disconnected).containsExactly("access-sandbox-pat");
        Account kept = account(patsOwn, checking);
        assertThat(kept).isNotNull();
        assertThat(kept.source()).isEqualTo(AccountSource.MANUAL);
        assertThat(kept.connectionId()).isNull();
        assertThat(kept.ownerUserId()).isEqualTo(pat);
        assertThat(rowsOf(patsOwn, "transactions", checking)).isEqualTo(1);
        assertThat(rowsOf(patsOwn, "balance_snapshots", checking)).isEqualTo(1);
    }

    // An account moved into this household from a bank linked in another: deleting it here
    // remembers it on that bank, so the next sync there doesn't bring it back.
    @Test
    void deletingTheHouseholdTombstonesAccountsMovedIn() throws Exception {
        UUID patsBank =
                TestHousehold.call(
                        patsOwn,
                        () ->
                                connections.insert(
                                        patsOwn,
                                        pat,
                                        "plaid",
                                        "item-" + UUID.randomUUID(),
                                        "ins_1",
                                        "Test Bank",
                                        null,
                                        cipher.encrypt("access-sandbox-own"),
                                        Visibility.SHARED));
        UUID card =
                TestHousehold.call(
                        patsOwn,
                        () ->
                                accounts.insertLinked(
                                        patsOwn,
                                        pat,
                                        Visibility.SHARED,
                                        new NewLinkedAccount(
                                                patsBank,
                                                "acc-card",
                                                "Card",
                                                "Test Bank",
                                                "1111",
                                                "credit",
                                                "credit card",
                                                AccountKind.DEBT,
                                                true,
                                                "USD",
                                                null,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null)));
        RequestPostProcessor asPatInOwn =
                request ->
                        inHousehold(patsOwn).postProcessRequest(asPat.postProcessRequest(request));
        send(
                        asPatInOwn,
                        post("/api/v1/accounts/" + card + "/move"),
                        "{\"householdId\":\"" + household + "\"}")
                .andExpect(status().isOk());
        leave(asPat, "{}").andExpect(status().isNoContent());

        deleteHousehold(asAnn, "The Lake House").andExpect(status().isNoContent());

        assertThat(fake.disconnected).isEmpty();
        assertThat(
                        TestHousehold.call(
                                patsOwn,
                                () -> accounts.isTombstoned(patsOwn, patsBank, "acc-card")))
                .isTrue();
        assertThat(
                        TestHousehold.call(patsOwn, () -> connections.findById(patsOwn, patsBank))
                                .orElseThrow()
                                .status())
                .isEqualTo("active");
    }

    // --- About you, shared inside the household (spec, About you is shared inside the household)
    // ---

    private ResultActions putAbout(RequestPostProcessor who, String body) throws Exception {
        return send(who, put("/api/v1/me/about"), body);
    }

    private String personPath(UUID person) {
        return "$.people[?(@.id == '" + person + "')]";
    }

    @Test
    void householdSeesEachOthersAboutYou() throws Exception {
        memberships.setRole(household, pat, Role.GUEST);
        RequestPostProcessor asGuestPat = TestOwner.asGuest(pat, PAT_EMAIL);
        putAbout(
                        asAnn,
                        "{\"birthYear\":1961,\"sex\":\"female\",\"livingSituation\":\"partner\","
                                + "\"grossIncomeYearly\":\"98765.43\"}")
                .andExpect(status().isOk());
        putAbout(asGuestPat, "{\"birthYear\":1999,\"grossIncomeYearly\":\"40000.00\"}")
                .andExpect(status().isOk());

        // A guest sees the admin's.
        send(asGuestPat, get("/api/v1/household"), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath(personPath(ann) + ".about.birthYear").value(1961))
                .andExpect(jsonPath(personPath(ann) + ".about.sex").value("female"))
                .andExpect(jsonPath(personPath(ann) + ".about.livingSituation").value("partner"))
                .andExpect(
                        jsonPath(personPath(ann) + ".about.grossIncomeYearly").value("98765.43"));
        // And the admin sees the guest's.
        send(asAnn, get("/api/v1/household"), "")
                .andExpect(jsonPath(personPath(pat) + ".about.birthYear").value(1999))
                .andExpect(
                        jsonPath(personPath(pat) + ".about.grossIncomeYearly").value("40000.00"));
    }

    @Test
    void aboutYouNeverCrossesHouseholds() throws Exception {
        users.setAboutYou(ann, new AboutYou(1961, "female", "partner", new BigDecimal("98765.43")));
        users.setAboutYou(pat, new AboutYou(1999, null, null, null));
        // Kim shares Pat's own household, which Ann isn't in.
        UUID kim = TestOwner.addMember(jdbc, patsOwn, "kim@example.com", "Kim");
        RequestPostProcessor asKim = asMember(kim, "kim@example.com");

        for (String path : List.of("/api/v1/household", "/api/v1/peers")) {
            String body =
                    send(asKim, get(path), "")
                            .andExpect(status().isOk())
                            .andReturn()
                            .getResponse()
                            .getContentAsString();
            assertThat(body).doesNotContain(ann.toString()).doesNotContain("98765.43");
        }
        // Pat in their own household sees Kim, with nothing filled in, and no Ann.
        mvc.perform(get("/api/v1/household").with(asPat).with(inHousehold(patsOwn)))
                .andExpect(
                        jsonPath("$.people[*].id")
                                .value(
                                        org.hamcrest.Matchers.not(
                                                org.hamcrest.Matchers.hasItem(ann.toString()))))
                .andExpect(
                        jsonPath(personPath(kim) + ".about")
                                .value(org.hamcrest.Matchers.contains((Object) null)));
    }

    // There is still no path to write someone else's About you: a PUT changes only your own.
    @Test
    void onlyOwnerChangesAboutYou() throws Exception {
        users.setAboutYou(ann, new AboutYou(1961, "female", "partner", new BigDecimal("98765.43")));
        memberships.setRole(household, pat, Role.GUEST);

        putAbout(
                        TestOwner.asGuest(pat, PAT_EMAIL),
                        "{\"birthYear\":2000,\"grossIncomeYearly\":\"1.00\"}")
                .andExpect(status().isOk());

        assertThat(users.aboutYou(ann))
                .contains(new AboutYou(1961, "female", "partner", new BigDecimal("98765.43")));
        // Nor a path naming the person, even for an admin.
        send(asAnn, put("/api/v1/people/" + pat + "/about"), "{\"birthYear\":1950}")
                .andExpect(status().isNotFound());
        send(asAnn, put("/api/v1/household/people/" + pat + "/about"), "{\"birthYear\":1950}")
                .andExpect(status().is4xxClientError());
        assertThat(users.aboutYou(ann).orElseThrow().birthYear()).isEqualTo(1961);
        assertThat(users.aboutYou(pat).orElseThrow().birthYear()).isEqualTo(2000);
    }

    @Test
    void personWithNoAboutYouHasNullAbout() throws Exception {
        send(asAnn, get("/api/v1/household"), "")
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath(personPath(pat) + ".about")
                                .value(org.hamcrest.Matchers.contains((Object) null)));
    }

    // Yours lives in Profile, so your own row never carries it.
    @Test
    void ownRowHasNullAbout() throws Exception {
        users.setAboutYou(ann, new AboutYou(1961, "female", "partner", new BigDecimal("98765.43")));

        send(asAnn, get("/api/v1/household"), "")
                .andExpect(
                        jsonPath(personPath(ann) + ".you")
                                .value(org.hamcrest.Matchers.contains(true)))
                .andExpect(
                        jsonPath(personPath(ann) + ".about")
                                .value(org.hamcrest.Matchers.contains((Object) null)));
        send(asPat, get("/api/v1/household"), "")
                .andExpect(
                        jsonPath(personPath(ann) + ".about.birthYear")
                                .value(org.hamcrest.Matchers.contains(1961)));
    }
}
