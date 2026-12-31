package com.rankedfinance.demo;

import static com.rankedfinance.TestOwner.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.demo.DemoData.Flow;
import com.rankedfinance.plan.IncomeSourceService;
import com.rankedfinance.plan.IncomeSourcesResponse;
import com.rankedfinance.plan.PlanResponse;
import com.rankedfinance.plan.PlanService;
import com.rankedfinance.ranks.RankDaily;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

// The dev profile turns on Docker Compose; tests use Testcontainers instead.
@SpringBootTest(properties = "spring.docker.compose.enabled=false")
@ActiveProfiles("dev")
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, DemoSeederTest.Config.class})
class DemoSeederTest {

    /** The day the demo person's rank story is pinned on. */
    static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

    @TestConfiguration
    static class Config {
        // @Primary makes this clock win over ClockConfig's real one, so "today" never moves.
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-06-15T17:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired DemoSeeder seeder;
    @Autowired RankDaily daily;
    @Autowired PlanService plans;
    @Autowired IncomeSourceService incomeSources;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired MonthlyTotalsRepository totals;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;

    UUID owner;
    UUID household;

    @BeforeEach
    void createOwner() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private long count(String sql) {
        return jdbc.sql(sql).param("householdId", household).query(Long.class).single();
    }

    @Test
    void seedsAccountsTransactionsAndTotals() {
        seeder.seed(1);

        LocalDate today = LocalDate.now(clock.withZone(TestOwner.timeZone(jdbc, owner)));
        DemoData expected = DemoPersona.generate(DemoSeeder.SEED, today, 1);
        assertThat(count("select count(*) from accounts where household_id = :householdId"))
                .isEqualTo(17);
        assertThat(
                        count(
                                "select count(*) from accounts where household_id = :householdId"
                                        + " and source = 'manual' and update_reminder = 'never'"))
                .isEqualTo(17);
        assertThat(
                        count(
                                "select count(*) from accounts where household_id = :householdId and hidden"))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from accounts where household_id = :householdId"
                                        + " and closed_on is not null"))
                .isEqualTo(1);
        assertThat(count("select count(*) from transactions where household_id = :householdId"))
                .isEqualTo(expected.transactions().size());
        // The seeder's categorize pass stores every row's merchant key.
        assertThat(
                        count(
                                "select count(*) from transactions"
                                        + " where household_id = :householdId and merchant_key is null"))
                .isZero();
        assertThat(
                        count(
                                "select count(*) from balance_snapshots where household_id = :householdId"))
                .isEqualTo(expected.accounts().stream().mapToInt(a -> a.balances().size()).sum());

        // Categorization ran: every row has a category, and the card payments and the mortgage's
        // receiving side are transfers.
        assertThat(
                        count(
                                "select count(*) from transactions where household_id = :householdId"
                                        + " and category_id is null"))
                .isZero();
        assertThat(
                        count(
                                """
                                select count(*) from transactions t
                                join categories c on c.id = t.category_id
                                where t.household_id = :householdId and t.description like '%AUTOPAY%'
                                  and c.key <> 'transfer.card_payment'
                                """))
                .isZero();
        assertThat(
                        count(
                                """
                                select count(*) from transactions t
                                join categories c on c.id = t.category_id
                                join accounts a on a.id = t.account_id
                                where t.household_id = :householdId and a.kind = 'debt' and t.amount > 0
                                  and t.description like '%HOME MTG%'
                                  and c.key <> 'transfer.payment_received'
                                """))
                .isZero();
        // Transfer suggestions ran.
        assertThat(
                        count(
                                "select count(*) from transfer_suggestions where household_id ="
                                        + " :householdId and state = 'open'"))
                .isPositive();

        // Monthly totals ran, and last month's spending is what the generator meant to spend.
        YearMonth lastMonth = YearMonth.from(today).minusMonths(1);
        BigDecimal intended =
                expected.transactions().stream()
                        .filter(t -> t.flow() == Flow.SPENDING)
                        .filter(t -> YearMonth.from(t.date()).equals(lastMonth))
                        .map(t -> t.amount().negate())
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(totals.summary(TestOwner.householdOf(jdbc, owner), lastMonth).spending())
                .isEqualByComparingTo(intended);
        assertThat(totals.summary(TestOwner.householdOf(jdbc, owner), lastMonth).income())
                .isPositive();
    }

    @Test
    void seederWritesTheHomeWithItsLinkedLoan() throws Exception {
        seeder.seed(1);

        assertThat(
                        count(
                                "select count(*) from accounts h join accounts m"
                                        + " on m.id = h.linked_loan_id and m.household_id = h.household_id"
                                        + " where h.household_id = :householdId and h.kind = 'property'"
                                        + " and h.valuation_source = 'manual'"
                                        + " and h.address is null and m.name = 'Mortgage'"))
                .isEqualTo(1);
        mvc.perform(get("/api/v1/net-worth").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[?(@.key == 'property')].accountCount").value(2))
                .andExpect(
                        jsonPath("$.groups[?(@.key == 'property')].accounts[*].name")
                                .value(org.hamcrest.Matchers.containsInAnyOrder("Home", "Car")));
    }

    /** Each rank change as "date kind rank", oldest first. */
    private List<String> rankHistory() {
        return jdbc.sql(
                        """
                        select date || ' ' || kind || ' ' || rank from rank_history
                        where household_id = :householdId
                        order by date, seq
                        """)
                .param("householdId", household)
                .query(String.class)
                .list();
    }

    private void expectSilverCloseToGold() throws Exception {
        mvc.perform(get("/api/v1/ranks").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rank").value("silver"))
                .andExpect(jsonPath("$.ladder[2].key").value("silver"))
                .andExpect(jsonPath("$.ladder[2].state").value("reached"))
                .andExpect(jsonPath("$.ladder[3].key").value("gold"))
                .andExpect(jsonPath("$.ladder[3].state").value("in_progress"))
                .andExpect(jsonPath("$.ladder[3].progress.kind").value("target"))
                .andExpect(
                        jsonPath("$.ladder[3].progress.percent")
                                .value(
                                        org.hamcrest.Matchers.allOf(
                                                org.hamcrest.Matchers.greaterThanOrEqualTo(70),
                                                org.hamcrest.Matchers.lessThanOrEqualTo(95))));
    }

    @Test
    void theSeededPropertyIsThePrimaryResidence() {
        seeder.seed(1);

        assertThat(
                        count(
                                "select count(*) from accounts where household_id = :householdId"
                                        + " and kind = 'property' and primary_residence"))
                .isEqualTo(1);
    }

    @Test
    void cardAIsPaidInFullAndRainyDayIsTheEmergencyFund() {
        seeder.seed(1);

        List<Map<String, Object>> facts =
                jdbc.sql(
                                """
                                select name, debt_type, pays_in_full, emergency_fund,
                                       monthly_contribution
                                from accounts
                                where household_id = :householdId
                                  and (kind = 'debt' or pays_in_full or emergency_fund
                                       or monthly_contribution is not null)
                                order by name
                                """)
                        .param("householdId", household)
                        .query()
                        .listOfRows();
        assertThat(facts)
                .extracting(
                        row ->
                                row.get("name")
                                        + ": "
                                        + row.get("debt_type")
                                        + (Boolean.TRUE.equals(row.get("pays_in_full"))
                                                ? ", pays in full"
                                                : "")
                                        + (Boolean.TRUE.equals(row.get("emergency_fund"))
                                                ? ", emergency fund"
                                                : "")
                                        + (row.get("monthly_contribution") == null
                                                ? ""
                                                : ", " + row.get("monthly_contribution")))
                .containsExactly(
                        "401(k): null, 1250.00",
                        "Balance Card: card",
                        "Car Loan: auto",
                        "Cashback Card: card",
                        "Mortgage: mortgage",
                        "Rainy Day Savings: null, emergency fund",
                        "Rewards Card: card, pays in full");
    }

    @Test
    void demoPersonEndsAtSilverCloseToGold() throws Exception {
        seeder.seed(1);

        expectSilverCloseToGold();
        // One stored day per day of the history, and the daily job finds nothing left to do.
        assertThat(count("select count(*) from rank_days where household_id = :householdId"))
                .isEqualTo(TODAY.minusYears(1).datesUntil(TODAY.plusDays(1)).count());
        List<String> history = rankHistory();
        daily.evaluate(household);
        assertThat(rankHistory()).isEqualTo(history);
        expectSilverCloseToGold();
    }

    @Test
    void demoPlanStartsAtGoldWithADate() {
        seeder.seed(DemoSeeder.YEARS);

        PlanResponse plan = plans.plan(household);
        assertThat(plan.reached()).containsExactly("iron", "bronze", "silver");
        var first = plan.route().getFirst();
        assertThat(first.kind()).isEqualTo("rank");
        assertThat(first.rank()).isEqualTo("gold");
        assertThat(first.steps().getFirst().action()).isEqualTo("save_emergency_fund");
        assertThat(first.steps().getFirst().status()).isEqualTo("now");
        assertThat(first.steps().getFirst().projection()).isEqualTo("projected");
        assertThat(first.steps().getFirst().projectedOn()).isAfter(TODAY);
    }

    @Test
    void theDemoPaycheckIsAConfirmedIncomeSource() {
        seeder.seed(DemoSeeder.YEARS);

        PlanResponse plan = plans.plan(household);
        assertThat(plan.incomeMode()).isEqualTo("steady");
        assertThat(plan.income()).isEqualTo("9200.00");
        assertThat(new BigDecimal(plan.freePerMonth())).isPositive();
        assertThat(plan.incomeSummary())
                .singleElement()
                .satisfies(
                        s -> {
                            assertThat(s.name()).isEqualTo("ACME Payroll");
                            assertThat(s.earnerName()).isEqualTo("Owner");
                        });
        // It covers its own deposits, so Settings doesn't propose them again.
        IncomeSourcesResponse settings = incomeSources.list(household);
        assertThat(settings.sources().getFirst().accountName()).isEqualTo("Everyday Checking");
        assertThat(settings.proposals())
                .noneMatch(
                        p ->
                                p.merchantKey()
                                        .equals(settings.sources().getFirst().matchMerchantKey()));
    }

    @Test
    void demoHasAMoveOutGoalAfterGold() {
        seeder.seed(DemoSeeder.YEARS);

        PlanResponse plan = plans.plan(household);
        var goals =
                plan.route().stream()
                        .filter(s -> s.kind().equals("goals") && "gold".equals(s.afterRank()))
                        .findFirst()
                        .orElseThrow();
        assertThat(goals.steps()).hasSize(1);
        var goal = goals.steps().getFirst();
        assertThat(goal.name()).isEqualTo("Move-out fund");
        assertThat(goal.target()).isEqualTo("6000.00");
        assertThat(goal.targetDate()).isEqualTo(TODAY.plusMonths(10));
        assertThat(goal.accountId()).isNull();
        assertThat(plan.route().indexOf(goals))
                .isGreaterThan(plan.route().indexOf(plan.route().getFirst()));
    }

    // The climb needs the full history: the old card is cleared in 2021, so a short seed starts
    // after it and begins at Silver.
    @Test
    void demoHistoryClimbsIronBronzeSilver() throws Exception {
        seeder.seed(DemoSeeder.YEARS);

        List<String> history = rankHistory();
        assertThat(history).hasSize(3);
        assertThat(history.get(0)).isEqualTo(TODAY.minusYears(10) + " started iron");
        assertThat(history.get(1)).endsWith(" earned bronze");
        // The balance transfer clears the high-interest card; promotion is immediate, so Silver
        // is earned that day.
        assertThat(history.get(2)).isEqualTo(DemoPersona.BALANCE_TRANSFER + " earned silver");
        expectSilverCloseToGold();
    }

    // A fresh install's daily job stores "nothing yet" days before the demo is seeded.
    @Test
    void seedsAfterTheDailyJobRanOnTheEmptyInstall() throws Exception {
        daily.evaluate(household);

        seeder.seed(1);

        expectSilverCloseToGold();
    }

    @Test
    void refusesWhenTheOwnerHasAccounts() {
        accounts.insertManual(
                household,
                owner,
                new NewManualAccount(
                        "Checking",
                        null,
                        null,
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY));

        assertThatThrownBy(() -> seeder.seed(1)).isInstanceOf(IllegalStateException.class);

        assertThat(count("select count(*) from accounts where household_id = :householdId"))
                .isEqualTo(1);
        assertThat(count("select count(*) from transactions where household_id = :householdId"))
                .isZero();
        assertThat(
                        count(
                                "select count(*) from balance_snapshots"
                                        + " where household_id = :householdId"))
                .isZero();
    }

    // Any account in the household counts, even one the admin can't see.
    @Test
    void seedRefusesWhenTheHouseholdHasAccounts() {
        UUID member = TestOwner.addMember(jdbc, household, "member@example.com", "Member");
        accounts.insertManual(
                household,
                member,
                new NewManualAccount(
                        "Their checking",
                        null,
                        null,
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY,
                        null,
                        "private"));

        assertThatThrownBy(() -> seeder.seed(1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("household");

        assertThat(count("select count(*) from accounts where household_id = :householdId"))
                .isEqualTo(1);
        assertThat(count("select count(*) from transactions where household_id = :householdId"))
                .isZero();
    }

    // The seed fills one household, owned by its first admin, whoever else is on the install.
    @Test
    void seedsTheNamedHouseholdWhenThereAreSeveral() {
        UUID other = TestOwner.createPerson(jdbc, "other@example.com", "Other");
        UUID otherHousehold = TestOwner.householdOf(jdbc, other);

        assertThatThrownBy(() -> seeder.seed(1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("--seed-demo=");

        seeder.seed(otherHousehold, 1);

        TestHousehold.enter(otherHousehold);
        assertThat(
                        jdbc.sql(
                                        "select count(*) from accounts where household_id = :h"
                                                + " and owner_user_id = :o")
                                .param("h", otherHousehold)
                                .param("o", other)
                                .query(Long.class)
                                .single())
                .isEqualTo(17);
        TestHousehold.enter(household);
        assertThat(count("select count(*) from accounts where household_id = :householdId"))
                .isZero();
    }

    @Test
    void seedsTagsAndATagRule() {
        seeder.seed(1);

        assertThat(
                        jdbc.sql(
                                        """
                                        select g.name from tags g
                                        where exists (select 1 from transaction_tags tt
                                                      where tt.tag_id = g.id)
                                        order by g.name
                                        """)
                                .query(String.class)
                                .list())
                .containsExactly("Home remodel", "Tax deductible", "Vacation");
        assertThat(
                        jdbc.sql("select count(*) from transaction_tags where source = 'rule'")
                                .query(Integer.class)
                                .single())
                .isPositive();
    }
}
