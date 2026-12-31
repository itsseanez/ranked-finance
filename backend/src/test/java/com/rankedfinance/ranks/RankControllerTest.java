package com.rankedfinance.ranks;

import static com.rankedfinance.TestOwner.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import com.rankedfinance.accounts.NewAsset;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.accounts.ValuationSource;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

// A full-context test like the other controller tests: the sign-in and CurrentUser plumbing is
// what makes the 401 and the owner's id real.
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class})
class RankControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired RankRepository ranks;
    @Autowired AccountRepository accounts;
    @Autowired CategoryRepository categories;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired Clock clock;

    UUID ownerId;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, ownerId));
    }

    /**
     * The owner's date from the app's clock (frozen by {@link FixedClock}), the same "today" the
     * service uses, never the machine's date in the system zone.
     */
    private LocalDate today() {
        return LocalDate.now(clock.withZone(TestOwner.timeZone(jdbc, ownerId)));
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void signedOutRequestsGet401() throws Exception {
        mvc.perform(get("/api/v1/ranks")).andExpect(status().isUnauthorized());
    }

    @Test
    void aNewOwnerSeesTheWholeLadderUnranked() throws Exception {
        mvc.perform(get("/api/v1/ranks").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rank").value((Object) null))
                .andExpect(jsonPath("$.since").value((Object) null))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.atRisk").value((Object) null))
                .andExpect(jsonPath("$.history.length()").value(0))
                .andExpect(jsonPath("$.ladder.length()").value(9))
                .andExpect(jsonPath("$.ladder[0].key").value("iron"))
                .andExpect(jsonPath("$.ladder[0].name").value("Iron"))
                .andExpect(jsonPath("$.ladder[0].state").value("in_progress"))
                .andExpect(jsonPath("$.ladder[0].progress.kind").value("none"))
                .andExpect(jsonPath("$.ladder[1].state").value("next"))
                .andExpect(jsonPath("$.ladder[1].params.emergencyFund").value("1000.00"))
                .andExpect(jsonPath("$.ladder[1].progress.percent").value(0))
                .andExpect(jsonPath("$.ladder[1].lockedReason").value("choose_emergency_fund"))
                .andExpect(jsonPath("$.ladder[2].state").value("locked"))
                .andExpect(jsonPath("$.ladder[8].key").value("legend"))
                .andExpect(jsonPath("$.ladder[8].hint").value((Object) null))
                .andExpect(jsonPath("$.ladder[8].hintAccountId").value((Object) null));
    }

    // One property and no residence answer: the lowest rank from Diamond up that isn't met asks
    // which property is home and names it. With no spending history that is Diamond (unverified).
    @Test
    void theLowestUnmetRankAsksWhichPropertyIsHome() throws Exception {
        UUID home = property("Home");
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, ownerId), home, today(), new BigDecimal("500000.00"));

        mvc.perform(get("/api/v1/ranks").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ladder[5].hint").value("choose_primary_residence"))
                .andExpect(jsonPath("$.ladder[5].hintAccountId").value(home.toString()))
                .andExpect(jsonPath("$.ladder[8].hintAccountId").value((Object) null));
    }

    // A flagged home, a rental with no loan, and a mortgage linked to nothing: the lowest unmet
    // rank from Diamond up (Diamond, with no spending history) asks the user to link the loan.
    @Test
    void theLowestUnmetRankCarriesTheLinkRentalLoanHint() throws Exception {
        LocalDate today = today();
        UUID home = property("Home");
        UUID rental = property("Rental");
        UUID mortgage =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, ownerId),
                        ownerId,
                        new NewManualAccount(
                                "Mortgage",
                                null,
                                null,
                                AccountKind.DEBT,
                                "USD",
                                new BigDecimal("3.000"),
                                null,
                                UpdateReminder.MONTHLY,
                                DebtType.MORTGAGE));
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, ownerId), home, today, new BigDecimal("500000.00"));
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, ownerId), rental, today, new BigDecimal("400000.00"));
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, ownerId), mortgage, today, new BigDecimal("300000.00"));
        accounts.setPrimaryResidence(TestOwner.householdOf(jdbc, ownerId), home, true);

        mvc.perform(get("/api/v1/ranks").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ladder[5].hint").value("link_rental_loan"))
                .andExpect(jsonPath("$.ladder[5].hintAccountId").value(rental.toString()))
                .andExpect(jsonPath("$.ladder[8].hint").value((Object) null));
    }

    // Diamond asks for a year of spending: 2,000.00 a month in each of the last three complete
    // months makes the target 24,000.00, shown next to the multiple.
    @Test
    void diamondParamsCarryTheMultipleAndTarget() throws Exception {
        UUID checking =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, ownerId),
                        ownerId,
                        new NewManualAccount(
                                "Checking",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, ownerId), checking, today(), new BigDecimal("100.00"));
        YearMonth thisMonth = YearMonth.from(today());
        Set<YearMonth> months = new HashSet<>();
        for (int i = 1; i <= 3; i++) {
            YearMonth month = thisMonth.minusMonths(i);
            spend(checking, month.atDay(1), "-2000.00");
            months.add(month);
        }
        monthlyTotals.recompute(TestOwner.householdOf(jdbc, ownerId), months);

        mvc.perform(get("/api/v1/ranks").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ladder[5].key").value("diamond"))
                .andExpect(jsonPath("$.ladder[5].params.spendingMultiple").value("1"))
                .andExpect(jsonPath("$.ladder[5].params.target").value("24000.00"));
    }

    // An emergency fund toward Gold's 6,000.00 (three months of 2,000.00 spending), with 500.00 a
    // month free for the plan, gets a date; the ranks already met say "reached" and carry no date.
    @Test
    void ranksCarryTheirProjection() throws Exception {
        UUID fund =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, ownerId),
                        ownerId,
                        new NewManualAccount(
                                "Fund",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", fund)
                .update();
        YearMonth thisMonth = YearMonth.from(today());
        for (int i = 6; i >= 1; i--) {
            BigDecimal balance = new BigDecimal(1000 + 500 * (6 - i) + ".00");
            accounts.upsertSnapshot(
                    TestOwner.householdOf(jdbc, ownerId),
                    fund,
                    thisMonth.minusMonths(i).atEndOfMonth(),
                    balance);
        }
        Set<YearMonth> months = new HashSet<>();
        for (int i = 1; i <= 3; i++) {
            YearMonth month = thisMonth.minusMonths(i);
            spend(fund, month.atDay(1), "-2000.00");
            add(fund, month.atDay(1), "2500.00", "income.paycheck");
            months.add(month);
        }
        monthlyTotals.recompute(TestOwner.householdOf(jdbc, ownerId), months);

        mvc.perform(get("/api/v1/ranks").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ladder[0].projection").value("reached"))
                .andExpect(jsonPath("$.ladder[0].projectedOn").value((Object) null))
                .andExpect(jsonPath("$.ladder[1].projection").value("reached"))
                .andExpect(jsonPath("$.ladder[2].projection").value("reached"))
                .andExpect(jsonPath("$.ladder[3].key").value("gold"))
                .andExpect(jsonPath("$.ladder[3].projection").value("projected"))
                .andExpect(jsonPath("$.ladder[3].projectedOn").isString());
    }

    // With pay and expenses seen, the Ranks page shows the plan's date: Gold's date is the day
    // the plan's Gold step finishes.
    @Test
    void rankDatesComeFromThePlan() throws Exception {
        UUID fund =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, ownerId),
                        ownerId,
                        new NewManualAccount(
                                "Fund",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", fund)
                .update();
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, ownerId), fund, today(), new BigDecimal("1500.00"));
        YearMonth thisMonth = YearMonth.from(today());
        Set<YearMonth> months = new HashSet<>();
        for (int i = 1; i <= 3; i++) {
            YearMonth month = thisMonth.minusMonths(i);
            add(fund, month.atDay(1), "3000.00", "income.paycheck");
            spend(fund, month.atDay(2), "-2000.00");
            months.add(month);
        }
        monthlyTotals.recompute(TestOwner.householdOf(jdbc, ownerId), months);

        String plan =
                mvc.perform(get("/api/v1/plan").with(asAdmin(ownerId, TestOwner.EMAIL)))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        List<String> dates =
                JsonPath.read(
                        plan,
                        "$.route[*].steps[?(@.id == 'gold:save_emergency_fund')].projectedOn");
        String goldStep = dates.getFirst();
        // 4,500.00 to go at 1,000.00 a month.
        assertThat(goldStep).isEqualTo(today().plusMonths(5).toString());

        mvc.perform(get("/api/v1/ranks").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ladder[3].key").value("gold"))
                .andExpect(jsonPath("$.ladder[3].projection").value("projected"))
                .andExpect(jsonPath("$.ladder[3].projectedOn").value(goldStep));
    }

    // Two months in a row over income: the plan waits, and the ladder still reads as before, with
    // no date rather than a new kind of projection.
    @Test
    void spendingMoreThanComesInLeavesNoPace() throws Exception {
        UUID fund =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, ownerId),
                        ownerId,
                        new NewManualAccount(
                                "Fund",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", fund)
                .update();
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, ownerId), fund, today(), new BigDecimal("1500.00"));
        YearMonth thisMonth = YearMonth.from(today());
        Set<YearMonth> months = new HashSet<>();
        for (int i = 1; i <= 3; i++) {
            YearMonth month = thisMonth.minusMonths(i);
            add(fund, month.atDay(1), "3000.00", "income.paycheck");
            // The third month back leaves enough that the average is still under income.
            spend(fund, month.atDay(2), i == 3 ? "-500.00" : "-3100.00");
            months.add(month);
        }
        monthlyTotals.recompute(TestOwner.householdOf(jdbc, ownerId), months);

        mvc.perform(get("/api/v1/ranks").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ladder[2].projection").value("reached"))
                .andExpect(jsonPath("$.ladder[3].key").value("gold"))
                .andExpect(jsonPath("$.ladder[3].projection").value("no_pace"))
                .andExpect(jsonPath("$.ladder[3].projectedOn").value((Object) null))
                .andExpect(jsonPath("$.ladder[8].projection").value("no_pace"));
    }

    private void spend(UUID accountId, LocalDate date, String amount) {
        add(accountId, date, amount, "food.groceries");
    }

    private void add(UUID accountId, LocalDate date, String amount, String category) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, category_id)
                        values (:id, (select household_id from accounts where id = :a), :a, :p, :date, :amount, 'USD', false, 'x', :c)
                        """)
                .param("id", id)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .param("c", categories.findByKey(category).orElseThrow().id())
                .update();
    }

    private UUID property(String name) {
        return accounts.insertAsset(
                TestOwner.householdOf(jdbc, ownerId),
                ownerId,
                new NewAsset(
                        name,
                        AccountKind.PROPERTY,
                        "USD",
                        UpdateReminder.QUARTERLY,
                        null,
                        ValuationSource.MANUAL,
                        null,
                        null,
                        today().minusDays(40),
                        null));
    }

    // An at-risk warning carries its accounts list; the removed earningDays never comes back.
    @Test
    void theAtRiskWarningCarriesAccountsAndNoEarningDays() throws Exception {
        // Held Bronze, with the last two days showing Bronze unmet.
        LocalDate today = today();
        ranks.saveState(
                TestOwner.householdOf(jdbc, ownerId),
                Optional.of(Rank.BRONZE),
                today.minusDays(30));
        // The job always writes the "started" row with the state: the countdown reads from it.
        ranks.addHistory(
                TestOwner.householdOf(jdbc, ownerId),
                today.minusDays(30),
                Optional.of(Rank.BRONZE),
                RankRepository.Change.STARTED,
                false);
        ranks.upsertDays(
                TestOwner.householdOf(jdbc, ownerId),
                Map.of(
                        today.minusDays(1), TestDays.metUpTo(Rank.IRON),
                        today.minusDays(2), TestDays.metUpTo(Rank.IRON)));

        String json =
                mvc.perform(get("/api/v1/ranks").with(asAdmin(ownerId, TestOwner.EMAIL)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.atRisk.rank").value("bronze"))
                        .andExpect(jsonPath("$.atRisk.daysLeft").value(12))
                        .andExpect(jsonPath("$.atRisk.accounts.length()").value(0))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertThat(json).doesNotContain("earningDays");
    }

    /** Reading the page never writes: no rank day, state, or history row appears. */
    @Test
    void readingWritesNothing() throws Exception {
        mvc.perform(get("/api/v1/ranks").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk());

        for (String table : new String[] {"rank_days", "rank_state", "rank_history"}) {
            Integer rows = jdbc.sql("select count(*) from " + table).query(Integer.class).single();
            assertThat(rows).as(table).isZero();
        }
    }
}
