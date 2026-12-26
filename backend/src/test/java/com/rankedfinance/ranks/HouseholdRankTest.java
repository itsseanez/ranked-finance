package com.rankedfinance.ranks;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asMember;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.common.Visibility;
import com.rankedfinance.user.HouseholdRepository;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/**
 * One rank and one plan per household (milestone 5H): everyone in it sees the same rank, built from
 * the shared accounts only. A private account counts toward nothing, and can't be the emergency
 * fund or back a goal.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class})
class HouseholdRankTest {

    private static final String MEMBER_EMAIL = "member@example.com";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired AccountRepository accounts;
    @Autowired HouseholdRepository households;
    @Autowired RankDaily daily;
    @Autowired RankRepository ranks;
    @Autowired Clock clock;

    UUID admin;
    UUID household;
    UUID member;

    @BeforeEach
    void setUp() {
        admin = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, admin);
        TestHousehold.enter(household);
        member = TestOwner.addMember(jdbc, household, MEMBER_EMAIL, "Member");
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(households.timeZone(household)));
    }

    private UUID cash(UUID owner, String visibility, String balance, boolean emergencyFund) {
        UUID id =
                accounts.insertManual(
                        household,
                        owner,
                        new NewManualAccount(
                                "Savings",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.NEVER,
                                null,
                                visibility));
        accounts.upsertSnapshot(household, id, today(), new BigDecimal(balance));
        if (emergencyFund) {
            jdbc.sql("update accounts set emergency_fund = true where id = :id")
                    .param("id", id)
                    .update();
        }
        return id;
    }

    private UUID card(UUID owner, String visibility) {
        UUID id =
                accounts.insertManual(
                        household,
                        owner,
                        new NewManualAccount(
                                "Card",
                                null,
                                null,
                                AccountKind.DEBT,
                                "USD",
                                new BigDecimal("24.00"),
                                null,
                                UpdateReminder.NEVER,
                                DebtType.CARD,
                                visibility));
        accounts.upsertSnapshot(household, id, today(), new BigDecimal("900.00"));
        return id;
    }

    private String rankAs(UUID person, String email, boolean isAdmin) throws Exception {
        String body =
                mvc.perform(
                                get("/api/v1/ranks")
                                        .with(
                                                isAdmin
                                                        ? asAdmin(person, email)
                                                        : asMember(person, email)))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return JsonPath.read(body, "$.rank");
    }

    @Test
    void twoPeopleShareOneRank() throws Exception {
        // The member's shared savings and the admin's shared card: one household, one rank.
        cash(member, Visibility.SHARED, "5000.00", true);
        daily.evaluate(household);

        String adminSees = rankAs(admin, TestOwner.EMAIL, true);
        String memberSees = rankAs(member, MEMBER_EMAIL, false);
        assertThat(adminSees).isNotNull().isEqualTo(memberSees);
        assertThat(
                        jdbc.sql("select count(*) from rank_state where household_id = :h")
                                .param("h", household)
                                .query(Integer.class)
                                .single())
                .isEqualTo(1);
        assertThat(
                        jdbc.sql("select rank from rank_state where household_id = :h")
                                .param("h", household)
                                .query(String.class)
                                .single())
                .isEqualTo(adminSees);

        // The admin's card is the household's debt too, for both of them.
        card(admin, Visibility.SHARED);
        mvc.perform(get("/api/v1/ranks").with(asMember(member, MEMBER_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ladder[2].key").value("silver"))
                .andExpect(jsonPath("$.ladder[2].progress.amount").value("900.00"));
    }

    /** The account existed, at this balance, for the last {@code days} days. */
    private void addedDaysAgo(UUID id, int days, String balance) {
        for (int d = 0; d <= days; d++) {
            accounts.upsertSnapshot(household, id, today().minusDays(d), new BigDecimal(balance));
        }
        jdbc.sql("update accounts set created_at = :at where id = :id")
                .param(
                        "at",
                        Timestamp.from(
                                today().minusDays(days)
                                        .atTime(12, 0)
                                        .atZone(households.timeZone(household))
                                        .toInstant()))
                .param("id", id)
                .update();
    }

    private int historyRows() {
        return ranks.history(household, 50).size();
    }

    @Test
    void deletingAnAccountTakesBackTheRanksItEarned() throws Exception {
        UUID everyday = cash(admin, Visibility.SHARED, "500.00", false);
        addedDaysAgo(everyday, 9, "500.00");
        UUID fund = cash(admin, Visibility.SHARED, "5000.00", true);
        addedDaysAgo(fund, 3, "5000.00");
        daily.replay(household, today().minusDays(9), today().minusDays(1));
        daily.evaluate(household);
        assertThat(rankAs(admin, TestOwner.EMAIL, true)).isEqualTo("silver");

        mvc.perform(
                        delete("/api/v1/accounts/" + fund)
                                .with(asAdmin(admin, TestOwner.EMAIL))
                                .with(csrf()))
                .andExpect(status().is2xxSuccessful());

        mvc.perform(get("/api/v1/ranks").with(asAdmin(admin, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.rank").value("iron"))
                .andExpect(jsonPath("$.atRisk").isEmpty());
        assertThat(historyRows()).isEqualTo(1);
    }

    @Test
    void deletingAPrivateAccountLeavesTheHouseholdsRankHistoryAlone() throws Exception {
        UUID everyday = cash(admin, Visibility.SHARED, "500.00", false);
        addedDaysAgo(everyday, 5, "500.00");
        UUID hidden = cash(admin, Visibility.PRIVATE, "5000.00", false);
        addedDaysAgo(hidden, 5, "5000.00");
        daily.replay(household, today().minusDays(5), today().minusDays(1));
        daily.evaluate(household);
        // A row a redo would remove.
        ranks.addHistory(
                household,
                today().minusDays(1),
                Optional.of(Rank.BRONZE),
                RankRepository.Change.EARNED,
                false);

        mvc.perform(
                        delete("/api/v1/accounts/" + hidden)
                                .with(asAdmin(admin, TestOwner.EMAIL))
                                .with(csrf()))
                .andExpect(status().is2xxSuccessful());

        assertThat(historyRows()).isEqualTo(2);
    }

    @Test
    void privateSavingsDoNotCountTowardTheEmergencyFund() throws Exception {
        cash(admin, Visibility.SHARED, "500.00", true);
        // Marked before it went private (the API refuses it now); it still counts for nothing.
        cash(member, Visibility.PRIVATE, "5000.00", true);
        // A private card is no household debt either.
        card(member, Visibility.PRIVATE);

        // Even its owner, who sees the private account, sees the household's numbers.
        mvc.perform(get("/api/v1/ranks").with(asMember(member, MEMBER_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ladder[1].key").value("bronze"))
                .andExpect(jsonPath("$.ladder[1].progress.current").value("500.00"))
                .andExpect(jsonPath("$.ladder[2].progress.amount").value("0.00"));
        daily.evaluate(household);
        assertThat(rankAs(member, MEMBER_EMAIL, false)).isEqualTo("iron");
    }

    @Test
    void allPrivateHouseholdIsUnrankedWithoutError() throws Exception {
        cash(member, Visibility.PRIVATE, "5000.00", true);
        card(admin, Visibility.PRIVATE);
        daily.evaluate(household);

        // The same start a brand-new install gets: no shared account, so no rank.
        for (var signIn :
                List.of(asAdmin(admin, TestOwner.EMAIL), asMember(member, MEMBER_EMAIL))) {
            mvc.perform(get("/api/v1/ranks").with(signIn))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.rank").value((Object) null))
                    .andExpect(jsonPath("$.ladder[0].state").value("in_progress"))
                    .andExpect(jsonPath("$.ladder[1].lockedReason").value("choose_emergency_fund"));
            mvc.perform(get("/api/v1/plan").with(signIn)).andExpect(status().isOk());
        }
    }

    @Test
    void newEmptyHouseholdHasNoRankAndNoPlanErrors() throws Exception {
        UUID other = TestOwner.createPerson(jdbc, "new@example.com", "New");
        UUID otherHousehold = TestOwner.householdOf(jdbc, other);
        // Another household's money never reaches it.
        cash(admin, Visibility.SHARED, "5000.00", true);
        daily.evaluate(household);
        TestHousehold.run(otherHousehold, () -> daily.evaluate(otherHousehold));

        mvc.perform(get("/api/v1/ranks").with(asAdmin(other, "new@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rank").value((Object) null))
                .andExpect(jsonPath("$.history.length()").value(0));
        mvc.perform(get("/api/v1/plan").with(asAdmin(other, "new@example.com")))
                .andExpect(status().isOk());
        assertThat(
                        TestHousehold.call(
                                otherHousehold,
                                () ->
                                        jdbc.sql(
                                                        "select count(*) from rank_state"
                                                                + " where household_id = :h")
                                                .param("h", otherHousehold)
                                                .query(Integer.class)
                                                .single()))
                .isZero();
    }

    /** A linked emergency-fund savings account whose bank needs reconnecting. */
    private UUID staleLinkedSavings(UUID owner, String name, String visibility) {
        UUID account = cash(owner, visibility, "5000.00", true);
        UUID connection = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into connections (id, household_id, linked_by_user_id, provider,
                          encrypted_credential, status, created_at)
                        values (:id, :h, :u, 'plaid', :cred, 'needs_reconnect', now())
                        """)
                .param("id", connection)
                .param("h", household)
                .param("u", owner)
                .param("cred", new byte[] {1})
                .update();
        jdbc.sql(
                        """
                        update accounts set source = 'provider', connection_id = :c,
                          provider_account_id = :p, name = :name where id = :id
                        """)
                .param("c", connection)
                .param("p", account.toString())
                .param("name", name)
                .param("id", account)
                .update();
        return account;
    }

    // The rank warning names the linked accounts to reconnect; another person's private account is
    // never among them, even when its bank needs reconnecting too.
    @Test
    void theReconnectWarningNeverNamesSomeoneElsesPrivateAccount() throws Exception {
        UUID joint = staleLinkedSavings(admin, "Joint Savings", Visibility.SHARED);
        staleLinkedSavings(member, "Secret Stash", Visibility.PRIVATE);
        ranks.saveState(household, java.util.Optional.of(Rank.BRONZE), today().minusDays(30));
        // The job always writes the "started" row with the state: the countdown reads from it.
        ranks.addHistory(
                household,
                today().minusDays(30),
                java.util.Optional.of(Rank.BRONZE),
                RankRepository.Change.STARTED,
                false);
        ranks.upsertDays(
                household,
                java.util.Map.of(
                        today().minusDays(1), TestDays.metUpTo(Rank.IRON),
                        today().minusDays(2), TestDays.metUpTo(Rank.IRON)));

        String body =
                mvc.perform(get("/api/v1/ranks").with(asAdmin(admin, TestOwner.EMAIL)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.atRisk.reason").value("reconnect_account"))
                        .andExpect(jsonPath("$.atRisk.accounts.length()").value(1))
                        .andExpect(jsonPath("$.atRisk.accounts[0].id").value(joint.toString()))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertThat(body).doesNotContain("Secret Stash");
    }

    @Test
    void privateAccountCannotBeEmergencyFund() throws Exception {
        UUID savings = cash(member, Visibility.PRIVATE, "5000.00", false);

        mvc.perform(
                        patch("/api/v1/accounts/" + savings)
                                .with(asMember(member, MEMBER_EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"emergencyFund\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("emergencyFund"));
    }

    @Test
    void privateAccountCannotBackAGoal() throws Exception {
        UUID savings = cash(member, Visibility.PRIVATE, "5000.00", false);

        mvc.perform(
                        post("/api/v1/plan/goals")
                                .with(asMember(member, MEMBER_EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"name":"Trip","targetAmount":"1000","accountId":"%s"}
                                        """
                                                .formatted(savings)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("accountId"));
    }
}
