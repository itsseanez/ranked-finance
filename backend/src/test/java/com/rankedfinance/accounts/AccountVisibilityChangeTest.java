package com.rankedfinance.accounts;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asMember;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.plan.PlanRepository;
import com.rankedfinance.sync.ConnectionRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Its owner can make an account private or share it again. The whole history moves into or out of
 * the household totals (the months it touches are recomputed); stored rank days stay as they were.
 * An account the household relies on (emergency fund, a goal, ...) can't be made private until it
 * is unlinked there (409 account_in_use).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class})
class AccountVisibilityChangeTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 27);

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired AccountRepository accounts;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired PlanRepository plan;
    @Autowired ConnectionRepository connections;
    @Autowired PlatformTransactionManager transactionManager;

    UUID admin;
    UUID household;
    UUID member;
    RequestPostProcessor asAdmin;
    RequestPostProcessor asMember;

    @BeforeEach
    void createHousehold() {
        admin = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, admin);
        jdbc.sql("update households set time_zone = 'America/Los_Angeles' where id = :id")
                .param("id", household)
                .update();
        TestHousehold.enter(household);
        member = TestOwner.addMember(jdbc, household, "member@example.com", "Sam");
        asAdmin = asAdmin(admin, TestOwner.EMAIL);
        asMember = asMember(member, "member@example.com");
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID cash(UUID owner, String name) {
        UUID id =
                accounts.insertManual(
                        household,
                        owner,
                        new NewManualAccount(
                                name,
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
        accounts.upsertSnapshot(household, id, TODAY, new BigDecimal("100.00"));
        return id;
    }

    private void spend(UUID accountId, LocalDate date, String amount) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id,
                          provider_transaction_id, date, amount, currency, pending, description)
                        values (:id, :h, :a, :p, :date, :amount, 'USD', false, 'x')
                        """)
                .param("id", id)
                .param("h", household)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .update();
    }

    private void recompute(Set<YearMonth> months) {
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(s -> monthlyTotals.recompute(household, months));
    }

    /** The household's monthly totals, summed per month. */
    private Map<LocalDate, BigDecimal> totals() {
        return jdbc
                .sql(
                        "select month, sum(amount) as total from monthly_totals"
                                + " where household_id = :h group by month")
                .param("h", household)
                .query(
                        (rs, i) ->
                                Map.entry(
                                        rs.getDate("month").toLocalDate(),
                                        rs.getBigDecimal("total")))
                .list()
                .stream()
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private ResultActions setVisibility(RequestPostProcessor who, UUID id, String visibility)
            throws Exception {
        return mvc.perform(
                patch("/api/v1/accounts/" + id + "/visibility")
                        .with(who)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visibility\":\"" + visibility + "\"}"));
    }

    @Test
    void makingPrivateRemovesItsHistoryFromHouseholdTotals() throws Exception {
        UUID kept = cash(admin, "Joint");
        UUID mine = cash(admin, "Mine");
        spend(kept, LocalDate.of(2026, 10, 3), "-10.00");
        spend(mine, LocalDate.of(2026, 10, 5), "-25.00");
        spend(mine, LocalDate.of(2026, 9, 5), "-40.00");
        recompute(Set.of(YearMonth.of(2026, 9), YearMonth.of(2026, 10)));
        assertThat(totals())
                .containsEntry(LocalDate.of(2026, 10, 1), new BigDecimal("-35.00"))
                .containsEntry(LocalDate.of(2026, 9, 1), new BigDecimal("-40.00"));

        setVisibility(asAdmin, mine, "private")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visibility").value("private"))
                .andExpect(jsonPath("$.inNetWorth").value(false));

        // Recomputed as if it had always been private: only the shared account is left.
        assertThat(totals())
                .containsEntry(LocalDate.of(2026, 10, 1), new BigDecimal("-10.00"))
                .doesNotContainKey(LocalDate.of(2026, 9, 1));

        // Sharing it again brings its whole history back.
        setVisibility(asAdmin, mine, "shared")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visibility").value("shared"));
        assertThat(totals())
                .containsEntry(LocalDate.of(2026, 10, 1), new BigDecimal("-35.00"))
                .containsEntry(LocalDate.of(2026, 9, 1), new BigDecimal("-40.00"));
    }

    private record RankDay(LocalDate date, String statuses, boolean skipped) {}

    private List<RankDay> pastRankDays() {
        return jdbc.sql(
                        "select date, statuses::text as statuses, skipped from rank_days"
                                + " where household_id = :h and date < :today order by date")
                .param("h", household)
                .param("today", TODAY)
                .query(
                        (rs, i) ->
                                new RankDay(
                                        rs.getDate("date").toLocalDate(),
                                        rs.getString("statuses"),
                                        rs.getBoolean("skipped")))
                .list();
    }

    @Test
    void makingPrivateLeavesPastRankDaysAlone() throws Exception {
        UUID mine = cash(admin, "Mine");
        for (int i = 1; i <= 3; i++) {
            jdbc.sql(
                            "insert into rank_days (household_id, date, statuses, skipped)"
                                    + " values (:h, :date, '{\"iron\": \"met\"}', false)")
                    .param("h", household)
                    .param("date", TODAY.minusDays(i))
                    .update();
        }
        List<RankDay> before = pastRankDays();
        assertThat(before).hasSize(3);

        setVisibility(asAdmin, mine, "private").andExpect(status().isOk());

        assertThat(pastRankDays()).isEqualTo(before);
    }

    @Test
    void onlyTheOwnerCanChangeVisibility() throws Exception {
        UUID adminsShared = cash(admin, "Joint");

        // Someone else, even an admin, gets 404 as for an account that doesn't exist.
        setVisibility(asMember, adminsShared, "private")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
        UUID membersPrivate = cash(member, "Hers");
        setVisibility(asMember, membersPrivate, "private").andExpect(status().isOk());
        setVisibility(asAdmin, membersPrivate, "shared").andExpect(status().isNotFound());
        setVisibility(asAdmin, UUID.randomUUID(), "shared").andExpect(status().isNotFound());

        assertThat(accounts.findForJob(household, adminsShared).orElseThrow().visibility())
                .isEqualTo("shared");
        assertThat(accounts.findForJob(household, membersPrivate).orElseThrow().visibility())
                .isEqualTo("private");
        setVisibility(asAdmin, adminsShared, "secret").andExpect(status().isBadRequest());
    }

    @Test
    void makingPrivateIsRefusedWhileTheHouseholdUsesTheAccount() throws Exception {
        UUID fund = cash(admin, "Fund");
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", fund)
                .update();
        setVisibility(asAdmin, fund, "private")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("account_in_use"))
                .andExpect(
                        jsonPath("$.detail")
                                .value(org.hamcrest.Matchers.containsString("emergency fund")));

        UUID saved = cash(admin, "Savings");
        plan.insertGoal(household, "Trip", new BigDecimal("500.00"), null, saved, null);
        setVisibility(asAdmin, saved, "private")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("account_in_use"))
                .andExpect(
                        jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Trip")));

        UUID paidInto = cash(admin, "Paid into");
        jdbc.sql(
                        "insert into income_sources (id, household_id, name, type, schedule,"
                                + " planned_amount, account_id)"
                                + " values (gen_random_uuid(), :h, 'Day job', 'salary', 'monthly',"
                                + " 100, :a)")
                .param("h", household)
                .param("a", paidInto)
                .update();
        setVisibility(asAdmin, paidInto, "private")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("account_in_use"))
                .andExpect(
                        jsonPath("$.detail")
                                .value(
                                        org.hamcrest.Matchers.containsString(
                                                "the deposit account for income source"
                                                        + " \"Day job\"")));

        UUID loan =
                accounts.insertManual(
                        household,
                        admin,
                        new NewManualAccount(
                                "Mortgage",
                                null,
                                null,
                                AccountKind.DEBT,
                                "USD",
                                new BigDecimal("3.000"),
                                null,
                                UpdateReminder.MONTHLY,
                                DebtType.MORTGAGE,
                                "shared"));
        jdbc.sql(
                        "insert into plan_loan_routes (household_id, account_id, route)"
                                + " values (:h, :a, 'pay_off')")
                .param("h", household)
                .param("a", loan)
                .update();
        setVisibility(asAdmin, loan, "private")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("account_in_use"));
        jdbc.sql("delete from plan_loan_routes where account_id = :a").param("a", loan).update();

        UUID home =
                accounts.insertManual(
                        household,
                        admin,
                        new NewManualAccount(
                                "House",
                                null,
                                null,
                                AccountKind.PROPERTY,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
        accounts.setLinkedLoan(household, home, loan);
        setVisibility(asAdmin, loan, "private")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("account_in_use"))
                .andExpect(
                        jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("House")));

        accounts.setPrimaryResidence(household, home, true);
        setVisibility(asAdmin, home, "private")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("account_in_use"));

        // Nothing changed.
        for (UUID id : List.of(fund, saved, paidInto, loan, home)) {
            assertThat(accounts.findForJob(household, id).orElseThrow().visibility())
                    .isEqualTo("shared");
        }
    }

    @Test
    void aSharedAccountsDuplicateQuestionAboutItIsClearedWhenItGoesPrivate() throws Exception {
        UUID manual = cash(admin, "Typed checking");
        UUID connection =
                connections.insert(
                        household, admin, "plaid", "item-1", "ins_1", "Bank", new byte[] {1});
        UUID linked =
                accounts.insertLinked(
                        household,
                        admin,
                        new NewLinkedAccount(
                                connection,
                                "acc-1",
                                "Checking",
                                "Bank",
                                "1234",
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
                                manual));

        setVisibility(asAdmin, manual, "private").andExpect(status().isOk());

        // A shared account never asks about a private one: the question goes, so the linked
        // account counts (the private one counts in no household total, so nothing is doubled).
        assertThat(accounts.findForJob(household, linked).orElseThrow().possibleDuplicateOf())
                .isNull();
    }
}
