package com.rankedfinance.demo;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.categories.AccountTransactionsProbe;
import com.rankedfinance.categories.CategorizationService;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.categories.CategoryRuleRepository;
import com.rankedfinance.networth.NetWorthRange;
import com.rankedfinance.networth.NetWorthService;
import com.rankedfinance.networth.SnapshotFill;
import com.rankedfinance.peers.PeersProbe;
import com.rankedfinance.peers.PeersResponse;
import com.rankedfinance.plan.IncomeSourceService;
import com.rankedfinance.plan.PlanService;
import com.rankedfinance.ranks.RankDaily;
import com.rankedfinance.ranks.RankService;
import com.rankedfinance.ranks.RankView;
import com.rankedfinance.ranks.RanksResponse;
import com.rankedfinance.reports.RecapService;
import com.rankedfinance.reports.ReportFilter;
import com.rankedfinance.reports.ReportRange;
import com.rankedfinance.reports.ReportService;
import com.rankedfinance.reports.ReportTransactionPage;
import com.rankedfinance.reports.ReportTransactionsRepository;
import com.rankedfinance.reports.ReportTransactionsRepository.DrillDown;
import com.rankedfinance.user.AboutYou;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Seeds the full 10-year demo person into a throwaway Testcontainers database, then times the hot
 * reads and writes at that size against their budgets and prints each one's query plan. Too slow
 * for every build, so it runs only when asked: {@code ./mvnw test -Dtest=DemoSeederFullSizeTest
 * -Ddemo.fullSize=true}. A missed budget gets an index or a query fix, never a raised budget.
 *
 * <p>"Today" is fixed at 2026-06-15, the day the demo person's rank story is pinned on, so the run
 * also checks that story: Iron, then Bronze, then Silver, and close to Gold.
 */
@EnabledIfSystemProperty(named = "demo.fullSize", matches = "true")
@SpringBootTest(properties = "spring.docker.compose.enabled=false")
@ActiveProfiles("dev")
@Import({TestcontainersConfiguration.class, DemoSeederTest.Config.class})
class DemoSeederFullSizeTest {

    private static final int RUNS = 5;
    private static final String ACCOUNT_REPOSITORY = "com.rankedfinance.accounts.AccountRepository";
    private static final String NET_WORTH_REPOSITORY =
            "com.rankedfinance.networth.NetWorthRepository";
    private static final String INCOME_DEPOSIT_REPOSITORY =
            "com.rankedfinance.plan.IncomeDepositRepository";
    private static final String REVIEW_REPOSITORY = "com.rankedfinance.categories.TransactionRows";

    // The where clause of AccountTransactionsRepository.rows, after ReviewRepository.SELECT; the
    // first page asks for the default 50 + 1.
    private static final String PAGE_WHERE =
            """
            where t.household_id = :householdId and t.account_id = :accountId
              and not exists (select 1 from transactions c where c.parent_transaction_id = t.id)
            """;
    private static final String PAGE_ORDER = " order by t.date desc, t.id desc limit 51";
    private static final String SEARCH =
            " and (t.merchant ilike :pattern escape '\\' or t.description ilike :pattern escape '\\')";

    // Same SQL as AccountTransactionsRepository.months.
    private static final String MONTHS =
            """
            select to_char(date_trunc('month', t.date), 'YYYY-MM') as month,
                   coalesce(sum(t.amount) filter (where t.amount > 0), 0) as money_in,
                   coalesce(-sum(t.amount) filter (where t.amount < 0), 0) as money_out,
                   count(*) as n
            from transactions t
            where t.household_id = :householdId and t.account_id = :accountId
              and t.date >= :from and t.date < :to
              and not t.pending and t.parent_transaction_id is null
            group by 1
            order by 1 desc
            """;

    // Same SQL as the count in AccountTransactionsRepository.around: listed rows newer than the
    // target.
    private static final String AROUND_COUNT =
            """
            select (select count(*) from transactions o
                    where o.household_id = :householdId
                      and o.account_id = :accountId
                      and not exists (select 1 from transactions c
                                      where c.parent_transaction_id = o.id)
                      and (o.date, o.id) > (t.date, t.id))::int
            from transactions t
            where t.id = :id and t.household_id = :householdId
              and t.account_id = :accountId
              and not exists (select 1 from transactions c
                              where c.parent_transaction_id = t.id)
            """;

    // Same SQL as the cursor read in AccountTransactionsRepository.around.
    private static final String AROUND_CURSOR =
            """
            select t.date, t.id from transactions t
            where t.household_id = :householdId and t.account_id = :accountId
              and not exists (select 1 from transactions c
                              where c.parent_transaction_id = t.id)
            order by t.date desc, t.id desc offset :skip limit 1
            """;

    // Same SQL as the read at the start of CategorizationService.applyNewRule.
    private static final String RULE_MATCHES =
            """
            select id from transactions
            where household_id = :householdId and merchant_key = :merchantKey
              and category_source is distinct from 'user'
            """;

    // Same SQL as RankRepository.lastDays.
    private static final String RANK_LAST_DAYS =
            """
            select statuses::text as statuses from rank_days
            where household_id = :householdId and not skipped
            order by date desc
            limit :limit
            """;

    // Same SQL as RankFactsRepository.balancesByDay.
    private static final String RANK_BALANCES =
            """
            select s.date, s.account_id, s.balance
            from balance_snapshots s
            join accounts a on a.id = s.account_id
            where s.household_id = :householdId and s.date >= :from and s.date <= :to
              and a.visibility = 'shared'
            """;

    // Same SQL as RankFactsRepository.earliestTransaction, which the peers income card reads.
    private static final String EARLIEST_TRANSACTION =
            """
            select t.date
            from transactions t
            join counted_accounts a on a.id = t.account_id and a.household_id = t.household_id
            join households h on h.id = t.household_id
            where t.household_id = :householdId
              and a.visibility = 'shared'
              and a.currency = h.home_currency
              and not (a.closed_on is not null and t.date > a.closed_on)
              and t.pending = false
              and not exists (select 1 from transactions c where c.parent_transaction_id = t.id)
            order by t.date limit 1
            """;

    // Same SQL as PeerRepository.cuts.
    private static final String PEER_CUTS =
            """
            select value, sample_size, source, survey_year, dollar_month
            from peer_benchmarks
            where metric = :metric and unit = :unit and age_band = :ageBand
              and household_type = :householdType
              and item is not distinct from :item and percentile is not null
            order by percentile
            """;

    @Autowired DemoSeeder seeder;
    @Autowired UserRepository users;
    @Autowired HouseholdRepository households;
    @Autowired CategorizationService categorization;
    @Autowired CategoryRuleRepository rules;
    @Autowired CategoryRepository categories;
    @Autowired NetWorthService netWorth;
    @Autowired SnapshotFill fill;
    @Autowired RankDaily rankDaily;
    @Autowired RankService rankService;
    @Autowired PlanService planService;
    @Autowired IncomeSourceService incomeSourceService;
    @Autowired ReportService reportService;
    @Autowired RecapService recapService;
    @Autowired ReportTransactionsRepository reportTransactions;
    @Autowired ApplicationContext context;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;
    @Autowired PostgreSQLContainer postgres;
    @Autowired NamedParameterJdbcTemplate batchJdbc;

    /** One timed check: its median, its budget, and the plans of the SQL behind it. */
    private record Timing(
            String name, double medianMillis, long budgetMillis, List<String> plans) {}

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void tenYearsSeedsInUnderTwoMinutesAndQueriesStayFast() {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);

        long started = System.nanoTime();
        seeder.seed(DemoSeeder.YEARS);
        long seedMillis = (System.nanoTime() - started) / 1_000_000;

        analyzeAsOwner();
        LocalDate today = LocalDate.now(clock.withZone(households.timeZone(household)));
        LocalDate yesterday = today.minusDays(1);
        Date lastMonth = Date.valueOf(YearMonth.from(today).minusMonths(1).atDay(1));
        String home = households.homeCurrency(household);
        UUID checking =
                jdbc.sql(
                                "select id from accounts where household_id = :householdId"
                                        + " and name = 'Everyday Checking'")
                        .param("householdId", household)
                        .query(UUID.class)
                        .single();
        var transactions = new AccountTransactionsProbe(context);

        // Same SQL as ReviewRepository.uncategorized (first page, the default 50 + 1).
        List<String> review =
                explain(
                        constant(REVIEW_REPOSITORY, "SELECT")
                                + " where t.household_id = :householdId and not t.pending"
                                + " and c.key = 'uncategorized' and "
                                + com.rankedfinance.common.Visibility.VISIBLE_TO_VIEWER
                                + " order by t.date desc, t.id desc limit 51",
                        Map.of("householdId", household, "viewerId", owner));
        // Same SQL as MonthlyTotalsRepository.summary.
        List<String> monthSummary =
                explain(
                        """
                        select coalesce(-sum(m.amount) filter (where c.kind = 'spending'), 0)
                                   ::numeric(14,2) as spending,
                               coalesce(sum(m.amount) filter (where c.kind = 'income'), 0)
                                   ::numeric(14,2) as income
                        from monthly_totals m
                        join categories c on c.id = m.category_id
                        where m.household_id = :householdId and m.month = :month
                        """,
                        Map.of("householdId", household, "month", lastMonth));

        List<Timing> timings = new ArrayList<>();

        timings.add(
                time(
                        "NetWorthService.summary",
                        100,
                        () -> netWorth.netWorth(household, owner),
                        explain(
                                constant(ACCOUNT_REPOSITORY, "SELECT")
                                        + " and "
                                        + com.rankedfinance.common.Visibility.VISIBLE_TO_VIEWER
                                        + " order by a.created_at, a.id",
                                Map.of("householdId", household, "viewerId", owner)),
                        explain(
                                constant(NET_WORTH_REPOSITORY, "BALANCES_ON"),
                                Map.of("householdId", household, "date", today.minusDays(7)))));
        timings.add(
                historyTiming(
                        owner,
                        home,
                        NetWorthRange.THIRTY_DAYS,
                        today.minusDays(29),
                        yesterday,
                        1,
                        100));
        timings.add(
                time(
                        "NetWorthService.sparklines",
                        100,
                        () -> netWorth.sparklines(household, owner),
                        explain(
                                constant(NET_WORTH_REPOSITORY, "ACCOUNT_SNAPSHOTS"),
                                Map.of(
                                        "householdId",
                                        household,
                                        "viewerId",
                                        owner,
                                        "from",
                                        today.minusDays(30),
                                        "to",
                                        today)),
                        explain(
                                constant(NET_WORTH_REPOSITORY, "GROUP_DAYS"),
                                Map.of(
                                        "householdId", household,
                                        "currency", home,
                                        "from", today.minusDays(30),
                                        "to", yesterday))));
        timings.add(
                historyTiming(
                        owner,
                        home,
                        NetWorthRange.ONE_YEAR,
                        today.minusDays(364),
                        yesterday,
                        1,
                        150));
        timings.add(
                historyTiming(
                        owner,
                        home,
                        NetWorthRange.ALL,
                        LocalDate.of(1900, 1, 1),
                        yesterday,
                        7,
                        200));

        // Home's Just me: the same reads over the accounts the owner owns (private ones included).
        timings.add(
                time(
                        "NetWorthService.summary (just me)",
                        100,
                        () -> netWorth.netWorth(household, owner, owner)));
        timings.add(
                historyTiming(
                        owner,
                        home,
                        NetWorthRange.THIRTY_DAYS,
                        today.minusDays(29),
                        yesterday,
                        1,
                        100,
                        true));
        timings.add(
                historyTiming(
                        owner,
                        home,
                        NetWorthRange.ONE_YEAR,
                        today.minusDays(364),
                        yesterday,
                        1,
                        150,
                        true));
        timings.add(
                historyTiming(
                        owner,
                        home,
                        NetWorthRange.ALL,
                        LocalDate.of(1900, 1, 1),
                        yesterday,
                        7,
                        200,
                        true));
        timings.add(
                time(
                        "NetWorthService.sparklines (just me)",
                        100,
                        () -> netWorth.sparklines(household, owner, owner),
                        explain(
                                constant(NET_WORTH_REPOSITORY, "GROUP_DAYS_OWNED"),
                                Map.of(
                                        "householdId", household,
                                        "ownerId", owner,
                                        "currency", home,
                                        "from", today.minusDays(30),
                                        "to", yesterday))));

        var firstPage = transactions.firstPage(household, owner, checking, null);
        YearMonth newest = YearMonth.parse(firstPage.months().getFirst().month());
        YearMonth oldest = YearMonth.parse(firstPage.months().getLast().month());
        // Same SQL as TransactionSearchRepository.search (the command bar's purchase search).
        timings.add(
                time(
                        "Purchase search \"amazon\" (command bar)",
                        100,
                        () -> transactions.search(household, owner, "amazon"),
                        explain(
                                constant(
                                        "com.rankedfinance.categories.TransactionSearchRepository",
                                        "SQL"),
                                Map.of(
                                        "householdId",
                                        household,
                                        "viewerId",
                                        owner,
                                        "pattern",
                                        "%amazon%",
                                        "limit",
                                        8))));
        // The worst case: nothing matches, so the whole date index is read.
        timings.add(
                time(
                        "Purchase search with no match (command bar)",
                        100,
                        () -> transactions.search(household, owner, "zzqx"),
                        List.of()));
        timings.add(
                time(
                        "Account detail first page (checking)",
                        100,
                        () -> transactions.firstPage(household, owner, checking, null),
                        explain(
                                page() + PAGE_ORDER,
                                Map.of(
                                        "householdId",
                                        household,
                                        "viewerId",
                                        owner,
                                        "accountId",
                                        checking)),
                        explain(
                                MONTHS,
                                Map.of(
                                        "householdId",
                                        household,
                                        "accountId",
                                        checking,
                                        "from",
                                        Date.valueOf(oldest.atDay(1)),
                                        "to",
                                        Date.valueOf(newest.plusMonths(1).atDay(1))))));
        // The worst case for opening a purchase: checking's oldest row, ten years back, so the
        // count and the offset both walk the whole account.
        UUID oldestRow =
                jdbc.sql(
                                "select id from transactions where household_id = :householdId"
                                        + " and account_id = :accountId"
                                        + " order by date, id limit 1")
                        .param("householdId", household)
                        .param("accountId", checking)
                        .query(UUID.class)
                        .single();
        int newerRows =
                jdbc.sql(AROUND_COUNT)
                        .param("householdId", household)
                        .param("accountId", checking)
                        .param("id", oldestRow)
                        .query(Integer.class)
                        .single();
        timings.add(
                time(
                        "Account detail around the oldest row (checking, command bar)",
                        100,
                        () -> transactions.around(household, owner, checking, oldestRow),
                        explain(
                                AROUND_COUNT,
                                Map.of(
                                        "householdId",
                                        household,
                                        "accountId",
                                        checking,
                                        "id",
                                        oldestRow)),
                        explain(
                                AROUND_CURSOR,
                                Map.of(
                                        "householdId",
                                        household,
                                        "accountId",
                                        checking,
                                        "skip",
                                        Math.max(0, newerRows / 50 * 50 - 1)))));
        timings.add(
                time(
                        "Account detail search q=STARBUCKS (checking)",
                        200,
                        () -> transactions.firstPage(household, owner, checking, "STARBUCKS"),
                        explain(
                                page() + SEARCH + PAGE_ORDER,
                                Map.of(
                                        "householdId",
                                        household,
                                        "viewerId",
                                        owner,
                                        "accountId",
                                        checking,
                                        "pattern",
                                        "%STARBUCKS%"))));

        // A rule for the most common merchant. Each run starts from the rows as the seed left them,
        // so all five runs do the full work, not just the first.
        rules.saveUserRule(
                household,
                "STARBUCKS",
                categories.findByKey("food.restaurants").orElseThrow().id());
        List<Map<String, Object>> before =
                jdbc.sql(
                                "select id, category_id, category_source from transactions"
                                        + " where household_id = :householdId"
                                        + " and merchant_key = 'STARBUCKS'")
                        .param("householdId", household)
                        .query()
                        .listOfRows();
        List<String> rulePlan =
                explain(RULE_MATCHES, Map.of("householdId", household, "merchantKey", "STARBUCKS"));
        int[] monthsRecomputed = new int[1];
        timings.add(
                timeEach(
                        "applyNewRule(STARBUCKS)",
                        500,
                        () -> restore(owner, before),
                        () ->
                                monthsRecomputed[0] =
                                        categorization.applyNewRule(household, "STARBUCKS").size(),
                        rulePlan));

        // Anything the seed left unfilled is written first, so the timed runs find nothing missing.
        fill.fillThrough(TestOwner.householdOf(jdbc, owner), today);
        int[] written = new int[1];
        timings.add(
                time(
                        "SnapshotFill.fillThrough(today), nothing missing",
                        100,
                        () ->
                                written[0] +=
                                        fill.fillThrough(TestOwner.householdOf(jdbc, owner), today),
                        explain(
                                constant(SnapshotFill.class.getName(), "FILL"),
                                Map.of("householdId", household, "through", today))));

        // The seed already replayed the ranks; this is what it stored, read before the timings
        // below write the rows again.
        List<String> rankHistory = rankHistory(household);
        RanksResponse ranksPage = rankService.ranks(household);
        RankView gold = ranksPage.ladder().get(3);
        LocalDate firstDay = today.minusYears(DemoSeeder.YEARS);

        // The Ranks page reads today's snapshots and the newest stored days.
        timings.add(
                time(
                        "RankService.ranks (GET /api/v1/ranks)",
                        100,
                        () -> rankService.ranks(household),
                        explain(
                                RANK_BALANCES,
                                Map.of("householdId", household, "from", today, "to", today)),
                        explain(RANK_LAST_DAYS, Map.of("householdId", household, "limit", 30))));
        // The Plan page reads the same facts, then the goals, routes, and projections on top.
        timings.add(
                time(
                        "PlanService.plan (GET /api/v1/plan)",
                        150,
                        () -> planService.plan(household),
                        explain(
                                constant(INCOME_DEPOSIT_REPOSITORY, "EARNED"),
                                Map.of(
                                        "householdId",
                                        household,
                                        "from",
                                        today.withDayOfMonth(1),
                                        "to",
                                        today,
                                        "notEarned",
                                        List.of("income.interest")))));
        // Settings, Income: 16 weeks of deposits.
        timings.add(
                time(
                        "IncomeSourceService.list (GET /api/v1/plan/income-sources)",
                        100,
                        () -> incomeSourceService.list(household),
                        explain(
                                constant(INCOME_DEPOSIT_REPOSITORY, "RECENT"),
                                Map.of(
                                        "householdId",
                                        household,
                                        "from",
                                        today.minusDays(111),
                                        "to",
                                        today,
                                        "notEarned",
                                        List.of("income.interest")))));
        // How you compare: a couple 35-44, so every lookup finds its group without falling back,
        // with an income before tax so the ratio lookups run too. Spending, debts, assets, and
        // saved (5C-2) read one window of monthly totals and today's shared accounts.
        users.setAboutYou(owner, new AboutYou(1988, null, "partner", new BigDecimal("150000")));
        var peersProbe = new PeersProbe(context);
        PeersResponse peersPage = peersProbe.peers(household, owner);
        timings.add(
                time(
                        "PeerService.peers (GET /api/v1/peers)",
                        100,
                        () -> peersProbe.peers(household, owner),
                        explain(EARLIEST_TRANSACTION, Map.of("householdId", household)),
                        explain(
                                PEER_CUTS,
                                Map.of(
                                        "metric", "asset",
                                        "item", "cash",
                                        "unit", "household",
                                        "ageBand", "35_44",
                                        "householdType", "couple"))));
        Map<String, Boolean> reportPaths = new java.util.LinkedHashMap<>();
        addReportTimings(timings, reportPaths, owner, today, firstDay, checking);
        // Taking today's stored day away makes today a new day for the job, every run.
        timings.add(
                timeEach(
                        "RankDaily.evaluate, one new day",
                        200,
                        () ->
                                jdbc.sql(
                                                "delete from rank_days"
                                                        + " where household_id = :h and date = :date")
                                        .param("h", household)
                                        .param("date", today)
                                        .update(),
                        () -> rankDaily.evaluate(household)));
        // Ten years in one go, from no rank rows at all: too long to repeat, so it runs once.
        for (String table : List.of("rank_history", "rank_state", "rank_days")) {
            jdbc.sql("delete from " + table + " where household_id = :h")
                    .param("h", household)
                    .update();
        }
        long replayStarted = System.nanoTime();
        rankDaily.replay(household, firstDay, today);
        double replayMillis = (System.nanoTime() - replayStarted) / 1_000_000.0;
        List<String> replayPlans =
                new ArrayList<>(
                        explain(
                                RANK_BALANCES,
                                Map.of("householdId", household, "from", firstDay, "to", today)));
        timings.add(
                new Timing(
                        "RankDaily.replay, 10 years (one run)", replayMillis, 30_000, replayPlans));
        List<String> replayedAgain = rankHistory(household);

        StringBuilder report = new StringBuilder();
        for (Timing t : timings) {
            report.append(
                    String.format(
                            "%-50s %8.1f ms  (budget %d ms)%n",
                            t.name(), t.medianMillis(), t.budgetMillis()));
        }
        StringBuilder plans = new StringBuilder();
        for (Timing t : timings) {
            plans.append("--- ").append(t.name()).append(" ---\n");
            t.plans().forEach(p -> plans.append(p).append('\n'));
        }

        System.out.printf(
                """
                === Demo seed at full size ===
                transactions: %d, balance snapshots: %d, accounts: %d,
                open transfer suggestions: %d, monthly_totals rows: %d, uncategorized rows: %d
                seed: %d ms
                review-uncategorized plan:%n%s
                summary(month) plan:%n%s
                applyNewRule(STARBUCKS): %d months recomputed, %d rows matched
                rank: %s, Gold %s at %d%%
                peers: net worth p%s, income p%s (%s months)
                peers 5C-2: spending %s rows (%s months), debts total %s, assets %s rows, saved %s
                rank history: %s
                === Timings (median of %d) ===
                %s=== Plans: EXPLAIN (ANALYZE, BUFFERS) ===
                %s""",
                count("select count(*) from transactions where household_id = :h", household),
                count("select count(*) from balance_snapshots where household_id = :h", household),
                count("select count(*) from accounts where household_id = :h", household),
                count(
                        "select count(*) from transfer_suggestions where household_id = :h"
                                + " and state = 'open'",
                        household),
                count("select count(*) from monthly_totals where household_id = :h", household),
                count(
                        """
                        select count(*) from transactions t join categories c on c.id = t.category_id
                        where t.household_id = :h and c.key = 'uncategorized'
                        """,
                        household),
                seedMillis,
                String.join("\n", review),
                String.join("\n", monthSummary),
                monthsRecomputed[0],
                before.size(),
                ranksPage.rank(),
                gold.state(),
                gold.progress().percent(),
                peersPage.netWorth() == null ? "-" : peersPage.netWorth().percentile(),
                peersPage.income() == null ? "-" : peersPage.income().percentile(),
                peersPage.income() == null ? "-" : peersPage.income().monthsUsed(),
                peersPage.spending() == null ? "-" : peersPage.spending().rows().size(),
                peersPage.spending() == null ? "-" : peersPage.spending().monthsUsed(),
                peersPage.debts().total(),
                peersPage.assets().rows().size(),
                peersPage.saved() == null ? "-" : peersPage.saved().spentLess(),
                rankHistory,
                RUNS,
                report,
                plans);

        SoftAssertions soft = new SoftAssertions();
        soft.assertThat(seedMillis).as("seed").isLessThan(120_000);
        soft.assertThat(written[0]).as("fill rows written when nothing is missing").isZero();
        for (Timing t : timings) {
            soft.assertThat(t.medianMillis()).as(t.name()).isLessThan(t.budgetMillis());
        }
        reportPaths.forEach((name, ok) -> soft.assertThat(ok).as(name).isTrue());
        timings.stream()
                .filter(t -> t.name().startsWith("Reports") && t.name().endsWith("unfiltered"))
                .forEach(
                        t ->
                                soft.assertThat(String.join("\n", t.plans()))
                                        .as(t.name() + " reads monthly_totals")
                                        .contains("monthly_totals"));
        // Just me never reads monthly_totals (it holds the shared accounts' totals). A year is an
        // indexed date range over transactions; ten years is every row this one-household
        // database has, so a sequential scan is the cheaper plan there and only its budget counts.
        timings.stream()
                .filter(t -> t.name().startsWith("Reports") && t.name().endsWith("just me"))
                .forEach(
                        t ->
                                soft.assertThat(String.join("\n", t.plans()))
                                        .as(t.name() + " never reads monthly_totals")
                                        .doesNotContain("monthly_totals"));
        timings.stream()
                .filter(
                        t ->
                                t.name().equals("Reports last 12 months, just me")
                                        || t.name().equals("Reports this quarter by week"))
                .forEach(
                        t ->
                                soft.assertThat(String.join("\n", t.plans()))
                                        .as(t.name() + " reads a date index of transactions")
                                        .containsPattern(
                                                "Index (Only )?Scan (Backward )?(on|using) transactions_\\w*date")
                                        .doesNotContain("Seq Scan on transactions t "));
        timings.stream()
                .filter(
                        t ->
                                t.name().equals("Reports 10 years filtered to one tag")
                                        || t.name().startsWith("Tag page"))
                .forEach(
                        t ->
                                soft.assertThat(t.plans().stream().toList())
                                        .as(t.name() + " finds the tag's rows by its index")
                                        .anyMatch(
                                                l -> l.contains("transaction_tags_household_tag")));
        // The demo person's story: Iron from the first day, Bronze, then Silver on the day the
        // balance transfer clears the old card (promotion is immediate), and nothing higher, ever.
        soft.assertThat(rankHistory).as("rank history").hasSize(3);
        if (rankHistory.size() == 3) {
            soft.assertThat(rankHistory.get(0)).isEqualTo(firstDay + " started iron");
            soft.assertThat(rankHistory.get(1)).endsWith(" earned bronze");
            soft.assertThat(rankHistory.get(2))
                    .isEqualTo(DemoPersona.BALANCE_TRANSFER + " earned silver");
        }
        soft.assertThat(ranksPage.rank()).as("rank held").isEqualTo("silver");
        soft.assertThat(gold.key()).isEqualTo("gold");
        soft.assertThat(gold.state()).as("Gold's state").isEqualTo("in_progress");
        soft.assertThat(gold.progress().percent()).as("Gold percent").isBetween(70, 95);
        soft.assertThat(replayedAgain)
                .as("a second replay writes the same history")
                .isEqualTo(rankHistory);
        soft.assertAll();
    }

    private static final String REPORTS = "com.rankedfinance.reports.";

    /**
     * The Reports page: each timing runs what the endpoint runs, and explains the SQL it builds.
     */
    private void addReportTimings(
            List<Timing> timings,
            Map<String, Boolean> paths,
            UUID owner,
            LocalDate today,
            LocalDate firstDay,
            UUID checking) {
        UUID household = TestOwner.householdOf(jdbc, owner);
        ReportFilter none = new ReportFilter(Set.of(), Set.of(), Set.of());
        ReportFilter checkingOnly = new ReportFilter(Set.of(checking), Set.of(), Set.of());
        ReportFilter starbucks = new ReportFilter(Set.of(), Set.of(), Set.of("STARBUCKS"));
        ReportFilter justMe = new ReportFilter(Set.of(), Set.of(), Set.of(), owner);
        ReportRange last12 = reportService.range(household, "last_12_months");
        ReportRange allYears = reportService.range(household, "custom:" + firstDay + ".." + today);
        Map<String, Object> last12Params = reportParams(owner, last12, checkingOnly);
        // The path ReportTotals.byMonthAndCategory takes, checked on its inputs rather than on the
        // explained text (which names whatever SQL this test chose to explain).
        paths.put(
                "last 12 months unfiltered reads only monthly_totals",
                none.readsMonthlyTotals()
                        && last12.wholeMonthPart().equals(java.util.Optional.of(last12))
                        && last12.edgeParts().isEmpty());
        paths.put(
                "all 10 years unfiltered reads monthly_totals for its whole months",
                none.readsMonthlyTotals() && allYears.wholeMonthPart().isPresent());

        timings.add(
                time(
                        "Reports last 12 months, unfiltered",
                        300,
                        () -> reportService.report(household, last12, none),
                        splitPlans(owner, last12, none),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "merchantsSql", none),
                                reportParams(owner, last12, none, "limit", 10))));
        timings.add(
                time(
                        "Reports all 10 years, unfiltered",
                        500,
                        () -> reportService.report(household, allYears, none),
                        splitPlans(owner, allYears, none),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "merchantsSql", none),
                                reportParams(owner, allYears, none, "limit", 10))));
        timings.add(
                time(
                        "Reports 10 years filtered to one merchant (STARBUCKS)",
                        500,
                        () -> reportService.report(household, allYears, starbucks),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "transactionsSql", starbucks),
                                reportParams(owner, allYears, starbucks)),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "merchantsSql", starbucks),
                                reportParams(owner, allYears, starbucks, "limit", 10))));
        timings.add(
                time(
                        "Reports last 12 months filtered to checking",
                        300,
                        () -> reportService.report(household, last12, checkingOnly),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "transactionsSql", checkingOnly),
                                last12Params),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "merchantsSql", checkingOnly),
                                reportParams(owner, last12, checkingOnly, "limit", 10))));

        // A quarter's running total reads spending per day for this quarter and the last one.
        ReportRange quarter = reportService.range(household, "this_quarter");
        timings.add(
                time(
                        "Reports this quarter filtered to checking",
                        300,
                        () -> reportService.report(household, quarter, checkingOnly),
                        explain(
                                builtSql(
                                        REPORTS + "ReportTotals", "spendingByDaySql", checkingOnly),
                                reportParams(owner, quarter, checkingOnly)),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "flowByDaySql", checkingOnly),
                                reportParams(owner, quarter, checkingOnly))));
        // Unfiltered, the per-day read is still a small part of the household's rows.
        timings.add(
                time(
                        "Reports this quarter by week",
                        300,
                        () -> reportService.report(household, quarter, none),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "flowByDaySql", none),
                                reportParams(owner, quarter, none)),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "incomeByDaySql", none),
                                reportParams(owner, quarter, none))));
        String payerSql = builtSql(REPORTS + "ReportTotals", "incomeByPayerAndMonthSql", none);
        String payerJustMeSql =
                builtSql(REPORTS + "ReportTotals", "incomeByPayerAndMonthSql", justMe);
        timings.add(
                time(
                        "Income by payer and month, last 12 months",
                        100,
                        () -> queryRows(payerSql, reportParams(owner, last12, none)),
                        explain(payerSql, reportParams(owner, last12, none))));
        timings.add(
                time(
                        "Income by payer and month, 10 years",
                        200,
                        () -> queryRows(payerSql, reportParams(owner, allYears, none)),
                        explain(payerSql, reportParams(owner, allYears, none))));
        timings.add(
                time(
                        "Income by payer and month, 10 years, just me",
                        200,
                        () -> queryRows(payerJustMeSql, reportParams(owner, allYears, justMe)),
                        explain(payerJustMeSql, reportParams(owner, allYears, justMe))));

        DrillDown incomeNoPayer = new DrillDown(null, null, null, null, "income", true);
        timings.add(
                time(
                        "Report transactions first page, income (noMerchant), 10 years",
                        100,
                        () ->
                                reportTransactions.page(
                                        household, owner, allYears, none, incomeNoPayer, null, 50),
                        explain(
                                builtSql(
                                        REPORTS + "ReportTransactionsRepository",
                                        "pageSql",
                                        none,
                                        incomeNoPayer,
                                        true),
                                reportParams(owner, allYears, none, "limit", 51))));
        timings.add(
                time(
                        "Report transactions summary, income (noMerchant), 10 years",
                        250,
                        () -> reportTransactions.summary(household, allYears, none, incomeNoPayer),
                        explain(
                                builtSql(
                                        REPORTS + "ReportTransactionsRepository",
                                        "summarySql",
                                        none,
                                        incomeNoPayer),
                                reportParams(owner, allYears, none))));

        DrillDown cashFlow = new DrillDown(null, null, null, null, "cash_flow");
        ReportTransactionPage cashFlowFirstPage =
                reportTransactions.page(household, owner, allYears, none, cashFlow, null, 50);
        ReportRange cashFlowDaySpan =
                new ReportRange(
                        allYears.key(),
                        cashFlowFirstPage.items().getLast().date(),
                        cashFlowFirstPage.items().getFirst().date());
        timings.add(
                time(
                        "Report transactions first page, cash_flow, 10 years",
                        100,
                        () ->
                                reportTransactions.page(
                                        household, owner, allYears, none, cashFlow, null, 50),
                        explain(
                                builtSql(
                                        REPORTS + "ReportTransactionsRepository",
                                        "pageSql",
                                        none,
                                        cashFlow,
                                        true),
                                reportParams(owner, allYears, none, "limit", 51)),
                        explain(
                                builtSql(
                                        REPORTS + "ReportTransactionsRepository",
                                        "dayTotalsSql",
                                        none,
                                        cashFlow),
                                reportParams(owner, cashFlowDaySpan, none))));
        timings.add(
                time(
                        "Report transactions summary, cash_flow, 10 years",
                        250,
                        () -> reportTransactions.summary(household, allYears, none, cashFlow),
                        explain(
                                builtSql(
                                        REPORTS + "ReportTransactionsRepository",
                                        "summarySql",
                                        none,
                                        cashFlow),
                                reportParams(owner, allYears, none))));

        DrillDown groceries = new DrillDown("food.groceries", null, null, null, null);
        timings.add(
                time(
                        "Drill-down first page, groceries, 10 years",
                        100,
                        () ->
                                reportTransactions.page(
                                        TestOwner.householdOf(jdbc, owner),
                                        owner,
                                        allYears,
                                        none,
                                        groceries,
                                        null,
                                        50),
                        explain(
                                builtSql(
                                        REPORTS + "ReportTransactionsRepository",
                                        "pageSql",
                                        none,
                                        groceries,
                                        true),
                                reportParams(
                                        owner,
                                        allYears,
                                        none,
                                        "limit",
                                        51,
                                        "drillCategory",
                                        "food.groceries"))));
        ReportTransactionPage secondPage =
                reportTransactions.page(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        allYears,
                        none,
                        groceries,
                        reportTransactions
                                .page(
                                        TestOwner.householdOf(jdbc, owner),
                                        owner,
                                        allYears,
                                        none,
                                        groceries,
                                        null,
                                        50)
                                .next(),
                        50);
        var cursorRow = secondPage.items().getLast();
        timings.add(
                time(
                        "Drill-down third page, groceries, 10 years",
                        100,
                        () -> {
                            ReportTransactionPage first =
                                    reportTransactions.page(
                                            household, owner, allYears, none, groceries, null, 50);
                            ReportTransactionPage second =
                                    reportTransactions.page(
                                            household,
                                            owner,
                                            allYears,
                                            none,
                                            groceries,
                                            first.next(),
                                            50);
                            return reportTransactions.page(
                                    household, owner, allYears, none, groceries, second.next(), 50);
                        },
                        explain(
                                builtSql(
                                        REPORTS + "ReportTransactionsRepository",
                                        "pageSql",
                                        none,
                                        groceries,
                                        false),
                                reportParams(
                                        owner,
                                        allYears,
                                        none,
                                        "limit",
                                        51,
                                        "drillCategory",
                                        "food.groceries",
                                        "beforeDate",
                                        Date.valueOf(cursorRow.date()),
                                        "beforeId",
                                        cursorRow.id()))));
        timings.add(
                time(
                        "Merchant search q=STAR",
                        100,
                        () -> reportTransactions.merchants(household, null, "STAR", 20),
                        explain(
                                builtSql(
                                        REPORTS + "ReportTransactionsRepository",
                                        "merchantsSql",
                                        true,
                                        false),
                                Map.of(
                                        "householdId",
                                        household,
                                        "limit",
                                        20,
                                        "pattern",
                                        "%STAR%"))));

        // Just me: the viewer's own accounts (here, every account: the demo person owns them all,
        // so this is Just me at its biggest). Never monthly_totals; always the filtered path over
        // the (household_id, date) index.
        paths.put("just me never reads monthly_totals", !justMe.readsMonthlyTotals());
        timings.add(
                time(
                        "Reports last 12 months, just me",
                        300,
                        () -> reportService.report(household, last12, justMe),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "transactionsSql", justMe),
                                reportParams(owner, last12, justMe)),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "merchantsSql", justMe),
                                reportParams(owner, last12, justMe, "limit", 10))));
        timings.add(
                time(
                        "Reports all 10 years, just me",
                        500,
                        () -> reportService.report(household, allYears, justMe),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "transactionsSql", justMe),
                                reportParams(owner, allYears, justMe))));
        timings.add(
                time(
                        "Merchant search q=STAR, just me",
                        100,
                        () -> reportTransactions.merchants(household, owner, "STAR", 20),
                        explain(
                                builtSql(
                                        REPORTS + "ReportTransactionsRepository",
                                        "merchantsSql",
                                        true,
                                        true),
                                Map.of(
                                        "householdId",
                                        household,
                                        "ownerId",
                                        owner,
                                        "limit",
                                        20,
                                        "pattern",
                                        "%STAR%"))));

        // Tags: always the filtered path over transactions. Vacation is on a few rows of every
        // year, so its own index finds them. Tax deductible is on half of all tagged rows, where
        // reading the whole (small) transaction_tags table is the cheaper plan, so only its budget
        // counts.
        UUID tag = tagNamed(household, "Vacation");
        UUID largest = tagNamed(household, "Tax deductible");
        timings.add(
                time(
                        "Reports 10 years filtered to the largest tag",
                        500,
                        () ->
                                reportService.report(
                                        household,
                                        allYears,
                                        new ReportFilter(
                                                null, null, null, null, Set.of(largest), false))));
        ReportFilter tagged = new ReportFilter(null, null, null, null, Set.of(tag), false);
        ReportFilter untagged = new ReportFilter(null, null, null, null, null, true);
        paths.put("a tag filter never reads monthly_totals", !tagged.readsMonthlyTotals());
        paths.put("untagged never reads monthly_totals", !untagged.readsMonthlyTotals());
        timings.add(
                time(
                        "Reports 10 years filtered to one tag",
                        500,
                        () -> reportService.report(household, allYears, tagged),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "transactionsSql", tagged),
                                reportParams(owner, allYears, tagged)),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "merchantsSql", tagged),
                                reportParams(owner, allYears, tagged, "limit", 10))));
        CurrentUser viewer = new CurrentUser(owner, household, Role.ADMIN);
        timings.add(
                time(
                        "Tag page since-first total (10 years)",
                        500,
                        () -> reportService.tagReport(viewer, null, tag),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "countedSpanSql", tagged),
                                reportParams(owner, allYears, tagged)),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "transactionsSql", tagged),
                                reportParams(owner, allYears, tagged)),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "countByMonthSql", tagged),
                                reportParams(owner, allYears, tagged))));
        timings.add(
                time(
                        "Reports last 12 months, untagged",
                        500,
                        () -> reportService.report(household, last12, untagged),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "transactionsSql", untagged),
                                reportParams(owner, last12, untagged)),
                        explain(
                                builtSql(REPORTS + "ReportTotals", "merchantsSql", untagged),
                                reportParams(owner, last12, untagged, "limit", 10))));
        addRecapTimings(timings, viewer, today, none, justMe);
    }

    /** The recaps: the list, and the newest complete month and year in both views. */
    private void addRecapTimings(
            List<Timing> timings,
            CurrentUser viewer,
            LocalDate today,
            ReportFilter household,
            ReportFilter justMe) {
        UUID householdId = viewer.householdId();
        String home = households.homeCurrency(householdId);
        YearMonth month = YearMonth.from(today).minusMonths(1);
        ReportRange monthRange = reportService.range(householdId, "month:" + month);
        int year = today.getYear() - 1;
        ReportRange yearRange = reportService.range(householdId, "year:" + year);
        timings.add(
                time(
                        "Recaps list",
                        100,
                        () -> recapService.list(viewer, null),
                        explain(
                                constant(NET_WORTH_REPOSITORY, "EARLIEST"),
                                Map.of("householdId", householdId, "currency", home))));
        for (ReportFilter filter : List.of(household, justMe)) {
            String scope = filter.justMe() ? "me" : "household";
            String view = filter.justMe() ? "just me" : null;
            timings.add(
                    time(
                            "Monthly recap (" + (view == null ? "last complete month" : view) + ")",
                            500,
                            () -> recapService.monthly(viewer, scope, month.toString()),
                            explain(
                                    builtSql(
                                            REPORTS + "ReportTransactionsRepository",
                                            "largestSpendingSql",
                                            filter),
                                    reportParams(viewer.id(), monthRange, filter, "limit", 10)),
                            explain(
                                    builtSql(REPORTS + "ReportTotals", "tagTotalsSql", filter),
                                    reportParams(viewer.id(), monthRange, filter))));
            timings.add(
                    time(
                            "Yearly recap (" + (view == null ? "last complete year" : view) + ")",
                            500,
                            () -> recapService.yearly(viewer, scope, year),
                            explain(
                                    builtSql(REPORTS + "ReportTotals", "tagTotalsSql", filter),
                                    reportParams(viewer.id(), yearRange, filter)),
                            explain(
                                    constant(
                                            "com.rankedfinance.ranks.RankFactsRepository",
                                            "BALANCES_ON_DATES"),
                                    Map.of(
                                            "householdId",
                                            householdId,
                                            "dates",
                                            Set.of(yearRange.from(), yearRange.to())))));
        }
        timings.add(
                time(
                        "Yearly recap (year to date)",
                        500,
                        () -> recapService.yearly(viewer, null, today.getYear())));
    }

    private UUID tagNamed(UUID household, String name) {
        return jdbc.sql("select id from tags where household_id = :h and name = :name")
                .param("h", household)
                .param("name", name)
                .query(UUID.class)
                .single();
    }

    /**
     * The plans of the statements an unfiltered byMonthAndCategory runs: monthly_totals for the
     * whole months, transactions for each partly covered edge month's days.
     */
    private List<String> splitPlans(UUID owner, ReportRange range, ReportFilter filter) {
        List<String> plans = new ArrayList<>();
        range.wholeMonthPart()
                .ifPresent(
                        whole ->
                                plans.addAll(
                                        explain(
                                                builtSql(
                                                        REPORTS + "ReportTotals",
                                                        "monthlyTotalsSql",
                                                        filter),
                                                monthlyParams(owner, whole))));
        for (ReportRange edge : range.edgeParts()) {
            plans.addAll(
                    explain(
                            builtSql(REPORTS + "ReportTotals", "transactionsSql", filter),
                            reportParams(owner, edge, filter)));
        }
        return plans;
    }

    private Map<String, Object> monthlyParams(UUID owner, ReportRange range) {
        return Map.of(
                "householdId",
                TestOwner.householdOf(jdbc, owner),
                "from",
                Date.valueOf(YearMonth.from(range.from()).atDay(1)),
                "to",
                Date.valueOf(YearMonth.from(range.to()).atDay(1)));
    }

    private Map<String, Object> reportParams(
            UUID owner, ReportRange range, ReportFilter filter, Object... extra) {
        Map<String, Object> params = new java.util.HashMap<>();
        params.put("householdId", TestOwner.householdOf(jdbc, owner));
        params.put("viewerId", owner);
        params.put("from", range.from());
        params.put("to", range.to());
        if (filter.justMe()) {
            params.put("ownerId", filter.ownerId());
        }
        if (!filter.accountIds().isEmpty()) {
            params.put("accountIds", filter.accountIds());
        }
        if (!filter.merchantKeys().isEmpty()) {
            params.put("merchantKeys", filter.merchantKeys());
        }
        if (!filter.tagIds().isEmpty()) {
            params.put("tagIds", filter.tagIds());
        }
        for (int i = 0; i < extra.length; i += 2) {
            params.put((String) extra[i], extra[i + 1]);
        }
        return params;
    }

    /** The SQL a package-private static builder returns, so the plan is of the query that runs. */
    private static String builtSql(String className, String method, Object... args) {
        try {
            for (var m : Class.forName(className).getDeclaredMethods()) {
                if (m.getName().equals(method) && m.getParameterCount() == args.length) {
                    m.setAccessible(true);
                    return (String) m.invoke(null, args);
                }
            }
            throw new IllegalStateException("no builder " + className + "." + method);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Each rank change as "date kind rank", oldest first. */
    private List<String> rankHistory(UUID household) {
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

    private Timing historyTiming(
            UUID owner,
            String home,
            NetWorthRange range,
            LocalDate from,
            LocalDate anchor,
            int step,
            long budget) {
        return historyTiming(owner, home, range, from, anchor, step, budget, false);
    }

    /** The same, for Home's Just me ({@code justMe}: the owner's own accounts) or the household. */
    private Timing historyTiming(
            UUID owner,
            String home,
            NetWorthRange range,
            LocalDate from,
            LocalDate anchor,
            int step,
            long budget,
            boolean justMe) {
        // Map.of refuses nulls, and HISTORY needs :group (null means every group).
        Map<String, Object> historyParams =
                new java.util.HashMap<>(
                        Map.of(
                                "householdId", TestOwner.householdOf(jdbc, owner),
                                "currency", home,
                                "from", from,
                                "anchor", anchor,
                                "step", step));
        historyParams.put("group", null);
        if (justMe) {
            historyParams.put("ownerId", owner);
        }
        UUID household = TestOwner.householdOf(jdbc, owner);
        return time(
                "history " + range.key() + (justMe ? " (just me)" : ""),
                budget,
                () -> netWorth.history(household, justMe ? owner : null, range, null),
                explain(
                        constant(NET_WORTH_REPOSITORY, justMe ? "HISTORY_OWNED" : "HISTORY"),
                        historyParams));
    }

    @SafeVarargs
    private Timing time(String name, long budget, Supplier<?> work, List<String>... plans) {
        return timeEach(name, budget, () -> {}, () -> work.get(), plans);
    }

    /** Runs {@code work} RUNS times, each after an untimed {@code reset}; returns the median. */
    @SafeVarargs
    private Timing timeEach(
            String name, long budget, Runnable reset, Runnable work, List<String>... plans) {
        double[] millis = new double[RUNS];
        for (int i = 0; i < RUNS; i++) {
            reset.run();
            long start = System.nanoTime();
            work.run();
            millis[i] = (System.nanoTime() - start) / 1_000_000.0;
        }
        Arrays.sort(millis);
        List<String> all = new ArrayList<>();
        Arrays.stream(plans).forEach(all::addAll);
        return new Timing(name, millis[RUNS / 2], budget, all);
    }

    /** Puts these rows' categories back as they were before the rule ran. */
    private void restore(UUID owner, List<Map<String, Object>> rows) {
        batchJdbc.batchUpdate(
                "update transactions set category_id = :categoryId, category_source = :source"
                        + " where household_id = :householdId and id = :id",
                rows.stream()
                        .map(
                                row ->
                                        new MapSqlParameterSource()
                                                .addValue("categoryId", row.get("category_id"))
                                                .addValue("source", row.get("category_source"))
                                                .addValue(
                                                        "householdId",
                                                        TestOwner.householdOf(jdbc, owner))
                                                .addValue("id", row.get("id")))
                        .toArray(SqlParameterSource[]::new));
    }

    private static String page() {
        return constant(REVIEW_REPOSITORY, "SELECT") + PAGE_WHERE;
    }

    /**
     * A SQL constant read from the class that runs it, so each plan is of the query that runs and
     * can't drift. Reflection is needed because the constants are private (like reading a module's
     * unexported variable, which plain JS can't do at all).
     */
    private static String constant(String className, String field) {
        try {
            var f = Class.forName(className).getDeclaredField(field);
            f.setAccessible(true);
            return (String) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Fresh planner statistics and a visibility map, as autovacuum keeps both in a running app (the
     * map is what lets Postgres answer from an index alone). They need the table owner: run as the
     * app role they are skipped without an error, and every plan would be guessed.
     */
    private void analyzeAsOwner() {
        try (var connection =
                        DriverManager.getConnection(
                                postgres.getJdbcUrl(),
                                postgres.getUsername(),
                                postgres.getPassword());
                var statement = connection.createStatement()) {
            statement.execute("vacuum analyze");
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private long count(String sql, UUID household) {
        return jdbc.sql(sql).param("h", household).query(Long.class).single();
    }

    private List<Map<String, Object>> queryRows(String sql, Map<String, ?> params) {
        var spec = jdbc.sql(sql);
        for (var entry : params.entrySet()) {
            spec = spec.param(entry.getKey(), entry.getValue());
        }
        return spec.query().listOfRows();
    }

    private List<String> explain(String sql, Map<String, ?> params) {
        var spec = jdbc.sql("explain (analyze, buffers) " + sql);
        for (var entry : params.entrySet()) {
            spec = spec.param(entry.getKey(), entry.getValue());
        }
        return spec.query(String.class).list();
    }
}
