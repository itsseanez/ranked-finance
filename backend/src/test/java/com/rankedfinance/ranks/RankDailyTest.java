package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.ranks.RankBuffer.AtRisk;
import com.rankedfinance.ranks.RankRepository.Change;
import com.rankedfinance.ranks.RankRepository.HistoryEntry;
import com.rankedfinance.ranks.RankRepository.State;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The job commits through its own TransactionTemplate, so the test runs outside a transaction. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({
    TestcontainersConfiguration.class,
    RankDailyTest.Config.class,
    RankDaily.class,
    RankRepository.class,
    RankFactsService.class,
    RankFactsRepository.class,
    RankDefinitions.class,
    MonthlyTotalsRepository.class,
    AccountRepository.class,
    UserRepository.class,
    HouseholdWriteLock.class,
    HouseholdRepository.class,
    MembershipRepository.class
})
class RankDailyTest {

    static final LocalDate START = LocalDate.of(2026, 9, 1);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TestConfiguration
    static class Config {
        @Bean
        MovableClock clock() {
            return new MovableClock(Instant.parse("2026-09-01T17:00:00Z"));
        }
    }

    @Autowired RankDaily daily;
    @Autowired RankRepository ranks;
    @Autowired AccountRepository accounts;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;
    @Autowired MovableClock clock;
    @Autowired RankDefinitions definitions;
    @Autowired PlatformTransactionManager transactionManager;

    UUID owner;
    UUID household;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    static LocalDate day(int n) {
        return START.plusDays(n);
    }

    /** Moves the clock to 1:00 PM on that day for the owner (New York until a zone is set). */
    private void goTo(int n) {
        clock.set(day(n).atTime(17, 0).toInstant(ZoneOffset.UTC));
    }

    private void evaluateOn(int n) {
        goTo(n);
        daily.evaluate(household);
    }

    private UUID savings(boolean emergencyFund) {
        UUID id =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        new NewManualAccount(
                                "Savings",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
        if (emergencyFund) {
            markEmergencyFund(id);
        }
        return id;
    }

    private void markEmergencyFund(UUID accountId) {
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", accountId)
                .update();
    }

    /** A card at 24%, which blocks Silver while it carries a balance. */
    private UUID card() {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, owner),
                owner,
                new NewManualAccount(
                        "Card",
                        null,
                        null,
                        AccountKind.DEBT,
                        "USD",
                        new BigDecimal("24.000"),
                        null,
                        UpdateReminder.MONTHLY,
                        DebtType.CARD));
    }

    private UUID loanWithNoApr() {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, owner),
                owner,
                new NewManualAccount(
                        "Loan",
                        null,
                        null,
                        AccountKind.DEBT,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY,
                        DebtType.AUTO));
    }

    private void balance(UUID accountId, int day, String amount) {
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, owner), accountId, day(day), new BigDecimal(amount));
    }

    /** One row per day, the way the snapshot fill leaves them. */
    private void balances(UUID accountId, int fromDay, int toDay, String amount) {
        for (int d = fromDay; d <= toDay; d++) {
            balance(accountId, d, amount);
        }
    }

    /**
     * The stored days, oldest first: each one's met prefix (the highest rank met along with every
     * rank below it), "none" for a day that met nothing, and "skipped" for a day the app missed.
     */
    private Map<LocalDate, String> days() {
        Map<LocalDate, String> out = new LinkedHashMap<>();
        jdbc.sql(
                        "select date, skipped, statuses::text as statuses from rank_days"
                                + " where household_id = :h order by date")
                .param("h", household)
                .query(
                        (rs, i) -> {
                            out.put(
                                    rs.getDate("date").toLocalDate(),
                                    rs.getBoolean("skipped")
                                            ? "skipped"
                                            : metPrefix(rs.getString("statuses")));
                            return null;
                        })
                .list();
        return out;
    }

    private static String metPrefix(String statuses) {
        JsonNode json = JSON.readTree(statuses);
        String prefix = "none";
        for (Rank rank : Rank.values()) {
            if (!"met".equals(json.get(rank.key()).asString())) {
                break;
            }
            prefix = rank.key();
        }
        return prefix;
    }

    private Optional<Rank> held() {
        return ranks.state(household).orElseThrow().rank();
    }

    /** The warning the Ranks page would show now, from the stored days. */
    private Optional<AtRisk> atRisk() {
        RankRules rules = definitions.rules();
        List<RankBuffer.Day> days = ranks.lastDays(household, rules.lookbackDays());
        List<LocalDate> dates = ranks.lastDates(household, rules.lookbackDays());
        return RankBuffer.atRisk(
                ranks.state(household).flatMap(State::rank),
                days,
                rules,
                RankBuffer.countable(dates, ranks.firstHeld(household)));
    }

    /** Stores evaluated days directly, as earlier runs of the job would have left them. */
    private void storeDays(int fromDay, int toDay, Rank metUpTo) {
        Map<LocalDate, RankBuffer.Day> stored = new LinkedHashMap<>();
        for (int d = fromDay; d <= toDay; d++) {
            stored.put(day(d), TestDays.metUpTo(metUpTo));
        }
        ranks.upsertDays(household, stored);
    }

    private List<HistoryEntry> history() {
        return ranks.history(household, 50);
    }

    private void deleteRankRows() {
        for (String table : List.of("rank_history", "rank_state", "rank_days")) {
            jdbc.sql("delete from " + table + " where household_id = :h")
                    .param("h", household)
                    .update();
        }
    }

    /** Bronze from the setup day: a marked fund of 1,500.00 and a card at 24% keep Silver away. */
    private UUID aBronzeHolder() {
        UUID fund = savings(true);
        balance(fund, 0, "1500.00");
        balance(card(), 0, "300.00");
        evaluateOn(0);
        assertThat(held()).contains(Rank.BRONZE);
        return fund;
    }

    @Test
    void theFirstRunSetsTheRankAtOnce() {
        balance(savings(false), 0, "500.00");

        evaluateOn(0);

        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.IRON), day(0)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
        assertThat(days()).containsExactly(Map.entry(day(0), "iron"));
    }

    @Test
    void aFirstRunWithNoAccountsWritesNoStateOrHistory() {
        evaluateOn(0);

        assertThat(ranks.state(household)).isEmpty();
        assertThat(history()).isEmpty();
        assertThat(days()).containsExactly(Map.entry(day(0), "none"));
    }

    @Test
    void theFirstAccountStartsTheRankAtOnce() {
        evaluateOn(0); // the job runs before the owner links anything
        evaluateOn(1);

        balance(savings(true), 2, "1500.00");
        evaluateOn(2);

        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.SILVER), day(2)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(2), Optional.of(Rank.SILVER), Change.STARTED, false));
    }

    @Test
    void sameDayHistoryIsNewestWrittenFirst() {
        for (Rank rank : Rank.values()) {
            ranks.addHistory(household, day(0), Optional.of(rank), Change.EARNED, false);
        }

        assertThat(history())
                .extracting(entry -> entry.rank().orElseThrow())
                .containsExactly(
                        Rank.LEGEND,
                        Rank.GRANDMASTER,
                        Rank.MASTER,
                        Rank.DIAMOND,
                        Rank.PLATINUM,
                        Rank.GOLD,
                        Rank.SILVER,
                        Rank.BRONZE,
                        Rank.IRON);
    }

    // Setting up takes more than one step (link, mark the emergency fund, enter an APR), so for
    // the whole first day the rank is whatever today's numbers meet.
    @Test
    void theFirstRankFollowsTodaysNumbersAllDay() {
        balance(savings(false), 0, "500.00"); // checking
        evaluateOn(0);
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));

        // Later the same day: an emergency fund of 25,000.00 and no debts.
        balance(savings(true), 0, "25000.00");
        evaluateOn(0);

        // Silver, not Gold: there is no spending history yet. Still one row, moved in place.
        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.SILVER), day(0)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(0), Optional.of(Rank.SILVER), Change.STARTED, false));
    }

    @Test
    void setupDayStillFollowsTodaysNumbers() {
        UUID fund = savings(true);
        balance(fund, 0, "500.00");
        evaluateOn(0);
        assertThat(held()).contains(Rank.IRON);

        balance(fund, 0, "1200.00"); // later the same day: Bronze
        balance(card(), 0, "300.00");
        evaluateOn(0);
        assertThat(held()).contains(Rank.BRONZE);

        balance(fund, 0, "900.00"); // and moved out again: not a countdown, just setup
        evaluateOn(0);

        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.IRON), day(0)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
        assertThat(atRisk()).isEmpty();

        // The next day the same numbers are still Iron, with nothing counting down.
        evaluateOn(1);
        assertThat(held()).contains(Rank.IRON);
        assertThat(atRisk()).isEmpty();
        assertThat(history()).hasSize(1);
    }

    @Test
    void theFirstRankCanGoDownOnItsFirstDayToo() {
        balance(savings(true), 0, "1500.00");
        evaluateOn(0);
        assertThat(held()).contains(Rank.SILVER);

        balance(card(), 0, "800.00"); // later the same day
        evaluateOn(0);

        // Not a drop: the day's setup just isn't finished.
        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.BRONZE), day(0)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(0), Optional.of(Rank.BRONZE), Change.STARTED, false));
    }

    @Test
    void fromTheSecondDayAnImprovementIsEarnedAtOnce() {
        balance(savings(false), 0, "500.00");
        evaluateOn(0);

        balance(savings(true), 1, "25000.00");
        evaluateOn(1);

        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.SILVER), day(1)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(1), Optional.of(Rank.SILVER), Change.EARNED, false),
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
    }

    // A balance typed by mistake and corrected the same day leaves no rank and no warning behind.
    @Test
    void aRankEarnedTodayIsTakenBackWhenTodaysNumbersNoLongerMeetIt() {
        UUID fund = savings(true);
        balance(fund, 0, "500.00");
        evaluateOn(0);
        balance(fund, 1, "25000.00");
        evaluateOn(1);
        assertThat(held()).contains(Rank.SILVER);

        balance(fund, 1, "500.00");
        evaluateOn(1);

        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.IRON), day(0)));
        assertThat(atRisk()).isEmpty();
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
    }

    @Test
    void aRankEarnedTodaySettlesAtWhatTodaysNumbersStillMeet() {
        UUID fund = savings(true);
        balance(fund, 0, "500.00");
        evaluateOn(0);
        balance(fund, 1, "25000.00");
        evaluateOn(1);

        balance(card(), 1, "800.00"); // Silver goes, Bronze is still met
        evaluateOn(1);

        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(1), Optional.of(Rank.BRONZE), Change.EARNED, false),
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
        assertThat(atRisk()).isEmpty();
    }

    @Test
    void aRankEarnedYesterdayGetsItsGrace() {
        UUID fund = savings(true);
        balance(fund, 0, "500.00");
        evaluateOn(0);
        balance(fund, 1, "25000.00");
        evaluateOn(1);

        balance(fund, 2, "500.00");
        evaluateOn(2);

        assertThat(held()).contains(Rank.SILVER);
        assertThat(atRisk()).contains(new AtRisk(Rank.SILVER, Rank.BRONZE, 13));
    }

    // Only what was earned today is taken back: a drop earlier the same day stays.
    @Test
    void takingBackARankEarnedTodayKeepsTodaysDrop() {
        balance(savings(true), 0, "1500.00");
        evaluateOn(0);
        UUID card = card();
        balances(card, 1, 14, "800.00");
        for (int d = 1; d <= 14; d++) {
            evaluateOn(d);
        }
        balance(card, 14, "0.00");
        evaluateOn(14);
        assertThat(held()).contains(Rank.SILVER);

        balance(card, 14, "800.00");
        evaluateOn(14);

        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.BRONZE), day(14)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(14), Optional.of(Rank.BRONZE), Change.DROPPED, false),
                        new HistoryEntry(day(0), Optional.of(Rank.SILVER), Change.STARTED, false));
    }

    @Test
    void anotherRunOnTheDayARankIsEarnedLeavesItsRowAlone() {
        UUID fund = savings(true);
        balance(fund, 0, "500.00");
        evaluateOn(0);
        balance(fund, 1, "25000.00");
        evaluateOn(1);
        List<UUID> before = historyIds();

        evaluateOn(1);

        assertThat(historyIds()).isEqualTo(before);
    }

    private List<UUID> historyIds() {
        return jdbc.sql("select id from rank_history where household_id = :h order by seq")
                .param("h", household)
                .query(UUID.class)
                .list();
    }

    // The first day ends at the owner's midnight; from then a rule that isn't met counts down.
    @Test
    void secondDayDropStartsTheGrace() {
        balance(savings(true), 0, "1500.00");
        evaluateOn(0);

        balance(card(), 1, "800.00");
        evaluateOn(1);

        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.SILVER), day(0)));
        assertThat(atRisk()).contains(new AtRisk(Rank.SILVER, Rank.SILVER, 13));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(0), Optional.of(Rank.SILVER), Change.STARTED, false));
    }

    @Test
    void aFirstDayThatEndsWithNoAccountHasNoRankAndNoHistory() {
        UUID checking = savings(false);
        balance(checking, 0, "500.00");
        evaluateOn(0);
        assertThat(held()).contains(Rank.IRON);

        accounts.setClosedOn(
                TestOwner.householdOf(jdbc, owner),
                checking,
                day(0)); // added by mistake and closed again
        evaluateOn(0);

        assertThat(ranks.state(household)).isEmpty();
        assertThat(history()).isEmpty();

        // The next account starts the rank afresh, at once.
        balance(savings(true), 1, "1500.00");
        evaluateOn(1);
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(1), Optional.of(Rank.SILVER), Change.STARTED, false));
    }

    // A rank lost and earned back on one date (not the first day) keeps both rows, in order.
    @Test
    void aRankLostAndEarnedBackOnOneDayReadsInOrder() {
        balance(savings(true), 0, "1500.00");
        evaluateOn(0); // started at Silver
        UUID card = card();
        balance(card, 1, "800.00");
        for (int d = 1; d <= 14; d++) {
            evaluateOn(d);
        }
        assertThat(held()).contains(Rank.BRONZE);

        balance(card, 14, "0.00"); // paid off later the same day
        evaluateOn(14);

        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(14), Optional.of(Rank.SILVER), Change.EARNED, true),
                        new HistoryEntry(day(14), Optional.of(Rank.BRONZE), Change.DROPPED, false),
                        new HistoryEntry(day(0), Optional.of(Rank.SILVER), Change.STARTED, false));
    }

    // The pause rule reads the days stored before it shipped: a met day between failing ones only
    // pauses the count, so the household that held Gold drops on the 14th failing day.
    @Test
    void firstEvaluationAfterDeployUsesStoredDays() {
        ranks.saveState(household, Optional.of(Rank.GOLD), day(0));
        ranks.addHistory(household, day(0), Optional.of(Rank.GOLD), Change.STARTED, false);
        storeDays(0, 0, Rank.GOLD);
        storeDays(1, 13, Rank.SILVER); // Gold failing 13 days
        storeDays(14, 14, Rank.GOLD); // met 1
        // Today: a marked fund of 1,500.00 and no spending history meets Silver, not Gold.
        balance(savings(true), 15, "1500.00");

        evaluateOn(15);

        assertThat(days()).containsEntry(day(15), "silver");
        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.SILVER), day(15)));
        assertThat(history().getFirst())
                .isEqualTo(
                        new HistoryEntry(day(15), Optional.of(Rank.SILVER), Change.DROPPED, false));
    }

    // Days before a rank was first held never count against it: reaching Gold for the first time
    // starts with the full grace, however long its rule failed before.
    @Test
    void rankFirstReachedYesterdayHasFullGrace() {
        ranks.saveState(household, Optional.of(Rank.GOLD), day(60));
        ranks.addHistory(household, day(0), Optional.of(Rank.SILVER), Change.STARTED, false);
        ranks.addHistory(household, day(60), Optional.of(Rank.GOLD), Change.EARNED, false);
        storeDays(0, 59, Rank.SILVER); // Gold's rule failing for 60 days
        storeDays(60, 60, Rank.GOLD);
        balance(savings(true), 61, "1500.00"); // Silver, not Gold

        evaluateOn(61);

        assertThat(held()).contains(Rank.GOLD);
        assertThat(atRisk()).contains(new AtRisk(Rank.GOLD, Rank.GOLD, 13));
        assertThat(history()).hasSize(2);
    }

    // A replay earns a rank partway through, so the day it was first held must be known inside the
    // loop, before anything is read back from the database. Bronze stands in for Gold here: Gold
    // needs months of spending history. Bronze fails from day 0 to 19 (before it is held), is
    // earned on day 20, then fails 5 days, meets 1 (a pause, not a clear), and fails 9 more: the
    // 14th counted failing day is day 35. Counting the days before day 20 would drop it on day 21;
    // not knowing when it began would never drop it.
    @Test
    void replayEarnsAndPausesWithinOneRun() {
        UUID fund = savings(true);
        balances(card(), 0, 39, "300.00"); // keeps Silver away
        balances(fund, 0, 19, "500.00");
        balance(fund, 20, "1500.00");
        balances(fund, 21, 25, "400.00");
        balance(fund, 26, "1500.00");
        balances(fund, 27, 39, "400.00");

        daily.replay(household, day(0), day(39));

        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(35), Optional.of(Rank.IRON), Change.DROPPED, false),
                        new HistoryEntry(day(20), Optional.of(Rank.BRONZE), Change.EARNED, false),
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
    }

    @Test
    void aGapWithNoSnapshotRowsSkipsTheMissedDays() {
        balance(savings(true), 1, "1500.00");
        evaluateOn(1);
        assertThat(held()).contains(Rank.SILVER);

        // Down for days 2 to 6, and the snapshot fill never ran for them or for today either:
        // the missed days are skipped, and today reads the latest balance.
        evaluateOn(7);

        Map<LocalDate, String> expected = new LinkedHashMap<>();
        expected.put(day(1), "silver");
        for (int d = 2; d <= 6; d++) {
            expected.put(day(d), "skipped");
        }
        expected.put(day(7), "silver");
        assertThat(days()).isEqualTo(expected);
        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.SILVER), day(1)));
        assertThat(history()).hasSize(1);
    }

    // Review Focus 1: the days the app was down neither count toward a grace nor cancel it.
    @Test
    void outageDaysAreSkipped() {
        UUID fund = aBronzeHolder();
        balances(fund, 1, 45, "400.00"); // under Bronze's line from day 1 on
        for (int d = 1; d <= 4; d++) {
            evaluateOn(d);
        }
        assertThat(atRisk()).contains(new AtRisk(Rank.BRONZE, Rank.BRONZE, 10));

        // Down for 40 days (5 to 44), then back on day 45.
        evaluateOn(45);

        assertThat(days().values()).filteredOn("skipped"::equals).hasSize(40);
        assertThat(held()).contains(Rank.BRONZE);
        // Day 5 of 14: not lost, not reset.
        assertThat(atRisk()).contains(new AtRisk(Rank.BRONZE, Rank.BRONZE, 9));
        assertThat(history()).hasSize(1);
    }

    @Test
    void skippedDaysAreNotReturnedByLastDays() {
        aBronzeHolder();
        evaluateOn(3);

        assertThat(ranks.lastDays(household, 10))
                .extracting(TestDays::metPrefix)
                .containsExactly(Optional.of(Rank.BRONZE), Optional.of(Rank.BRONZE));
        assertThat(ranks.latestDay(household)).contains(day(3));
        assertThat(days())
                .containsExactly(
                        Map.entry(day(0), "bronze"),
                        Map.entry(day(1), "skipped"),
                        Map.entry(day(2), "skipped"),
                        Map.entry(day(3), "bronze"));

        // A skipped day written again stays skipped; an evaluated one is never overwritten.
        ranks.upsertSkipped(household, List.of(day(2), day(3)));
        assertThat(days()).containsEntry(day(2), "skipped").containsEntry(day(3), "bronze");
    }

    @Test
    void replayRefusesAUserWhoHasRankRows() {
        balance(savings(false), 0, "500.00");
        evaluateOn(0);

        assertThatThrownBy(() -> daily.replay(household, day(0), day(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Replay needs a household that has never had a rank.");

        assertThat(days()).containsExactly(Map.entry(day(0), "iron"));
        assertThat(history()).hasSize(1);
    }

    // Before the first account, the daily job stores days that meet nothing. They are not a rank,
    // so a replay over those days writes them again (the demo seed relies on this).
    @Test
    void replayRewritesUnrankedDaysInsideItsRange() {
        evaluateOn(0);
        evaluateOn(1);
        balances(savings(false), 0, 1, "500.00");

        daily.replay(household, day(0), day(1));

        assertThat(days()).containsExactly(Map.entry(day(0), "iron"), Map.entry(day(1), "iron"));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
    }

    @Test
    void replayRefusesStoredDaysOutsideItsRange() {
        evaluateOn(0);
        balances(savings(false), 1, 2, "500.00");

        assertThatThrownBy(() -> daily.replay(household, day(1), day(2)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(days()).containsExactly(Map.entry(day(0), "none"));
        assertThat(history()).isEmpty();
    }

    @Test
    void replayStoresEveryDayEvaluated() {
        UUID fund = savings(true);
        balances(fund, 0, 1, "500.00");
        balances(fund, 2, 3, "1500.00");

        daily.replay(household, day(0), day(3));

        assertThat(days())
                .containsExactly(
                        Map.entry(day(0), "iron"),
                        Map.entry(day(1), "iron"),
                        Map.entry(day(2), "silver"),
                        Map.entry(day(3), "silver"));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(2), Optional.of(Rank.SILVER), Change.EARNED, false),
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
    }

    @Test
    void runningTwiceADayChangesNothing() {
        UUID fund = aBronzeHolder();
        balances(fund, 1, 14, "400.00");
        for (int d = 1; d <= 13; d++) {
            evaluateOn(d);
            evaluateOn(d);
            assertThat(atRisk())
                    .as("day %d", d)
                    .contains(new AtRisk(Rank.BRONZE, Rank.BRONZE, 14 - d));
        }

        // 26 runs, 13 days: one short of the grace.
        assertThat(days()).hasSize(14);
        assertThat(held()).contains(Rank.BRONZE);
        assertThat(history()).hasSize(1);

        evaluateOn(14);
        State afterOne = ranks.state(household).orElseThrow();
        List<HistoryEntry> historyAfterOne = history();
        evaluateOn(14);

        assertThat(afterOne.rank()).contains(Rank.IRON);
        assertThat(ranks.state(household)).contains(afterOne);
        assertThat(history()).isEqualTo(historyAfterOne).hasSize(2);
        assertThat(days()).hasSize(15);
    }

    @Test
    void aSecondRunUpdatesTodaysRow() {
        UUID savings = savings(true);
        balance(savings, 0, "500.00");
        evaluateOn(0);
        assertThat(days()).containsExactly(Map.entry(day(0), "iron"));

        balance(savings, 0, "1500.00");
        evaluateOn(0);

        assertThat(days()).containsExactly(Map.entry(day(0), "silver"));
    }

    @Test
    void theDayIsTheOwnersNotTheServers() {
        TestOwner.setTimeZone(jdbc, owner, "America/Los_Angeles");
        balance(savings(false), 0, "500.00");
        // 11:30 PM on Dec 6 in Los Angeles; the server's UTC date is already Dec 7.
        clock.set(Instant.parse("2026-12-07T07:30:00Z"));

        daily.evaluate(household);

        assertThat(days()).containsExactly(Map.entry(LocalDate.of(2026, 12, 6), "iron"));
        assertThat(ranks.state(household).orElseThrow().since())
                .isEqualTo(LocalDate.of(2026, 12, 6));
        assertThat(ranks.latestDay(household)).contains(LocalDate.of(2026, 12, 6));
    }

    // The emergency fund under Bronze's line is not lost that day: the grace starts.
    @Test
    void aShortEmergencyFundForADayKeepsTheRank() {
        UUID savings = savings(true);
        balance(savings, 0, "1500.00");
        evaluateOn(0);
        assertThat(held()).contains(Rank.SILVER);

        balance(savings, 1, "400.00");
        evaluateOn(1);

        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.SILVER), day(0)));
        assertThat(history()).hasSize(1);
        assertThat(days()).containsEntry(day(1), "iron");
    }

    @Test
    void aDebtWithNoAprKeepsSilverForFourteenDays() {
        balance(savings(true), 0, "1500.00");
        evaluateOn(0);
        assertThat(held()).contains(Rank.SILVER);

        UUID loan = loanWithNoApr();
        for (int d = 1; d <= 13; d++) {
            balance(loan, d, "9000.00");
            evaluateOn(d);
            assertThat(held()).as("day %d", d).contains(Rank.SILVER);
        }
        // Stored as unverified, not failed.
        assertThat(ranks.lastDays(household, 1).getFirst().outcomes())
                .containsEntry(Rank.BRONZE, Outcome.MET)
                .containsEntry(Rank.SILVER, Outcome.UNVERIFIED);

        balance(loan, 14, "9000.00");
        evaluateOn(14);

        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.BRONZE), day(14)));
        assertThat(history().getFirst())
                .isEqualTo(
                        new HistoryEntry(day(14), Optional.of(Rank.BRONZE), Change.DROPPED, false));
    }

    @Test
    void enteringAHighAprKeepsTheCountdownGoing() {
        balance(savings(true), 0, "1500.00");
        evaluateOn(0);
        UUID loan = loanWithNoApr();
        balance(loan, 1, "9000.00");
        evaluateOn(1);
        assertThat(held()).contains(Rank.SILVER);

        jdbc.sql("update accounts set apr = 12.000 where id = :id").param("id", loan).update();
        balance(loan, 2, "9000.00");
        evaluateOn(2);

        assertThat(held()).contains(Rank.SILVER);
        assertThat(ranks.lastDays(household, 1).getFirst().outcomes())
                .containsEntry(Rank.SILVER, Outcome.FAILED);
        assertThat(atRisk()).contains(new AtRisk(Rank.SILVER, Rank.SILVER, 12));
    }

    @Test
    void earningARankBackIsAComeback() {
        balance(savings(true), 0, "1500.00");
        evaluateOn(0); // started at Silver
        UUID card = card();
        balance(card, 1, "800.00");
        for (int d = 1; d <= 14; d++) {
            evaluateOn(d);
        }
        assertThat(history().getFirst())
                .isEqualTo(
                        new HistoryEntry(day(14), Optional.of(Rank.BRONZE), Change.DROPPED, false));

        balance(card, 15, "0.00"); // paid off
        evaluateOn(15);

        assertThat(history().getFirst())
                .isEqualTo(
                        new HistoryEntry(day(15), Optional.of(Rank.SILVER), Change.EARNED, true));
    }

    @Test
    void replayGivesTheSameRankAsDailyRuns() {
        UUID savings = savings(true);
        UUID card = card();
        balances(card, 0, 40, "300.00");
        balance(savings, 0, "500.00");
        balances(savings, 1, 20, "1500.00"); // Bronze from day 1
        balances(savings, 21, 40, "400.00"); // 14 days below: Iron again on day 34
        for (int d = 0; d <= 40; d++) {
            evaluateOn(d);
        }
        Map<LocalDate, String> dailyDays = days();
        Optional<State> dailyState = ranks.state(household);
        List<HistoryEntry> dailyHistory = history();
        assertThat(dailyHistory)
                .containsExactly(
                        new HistoryEntry(day(34), Optional.of(Rank.IRON), Change.DROPPED, false),
                        new HistoryEntry(day(1), Optional.of(Rank.BRONZE), Change.EARNED, false),
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));

        deleteRankRows();
        daily.replay(household, day(0), day(40));

        assertThat(days()).isEqualTo(dailyDays);
        assertThat(ranks.state(household)).isEqualTo(dailyState);
        assertThat(history()).isEqualTo(dailyHistory);
    }

    private void deleteAccount(UUID accountId) {
        accounts.delete(household, accountId);
    }

    @Test
    void redoFromADeletedAccountsFirstDayDropsTheRanksItEarnedWithNoGrace() {
        UUID everyday = savings(false);
        balances(everyday, 0, 8, "500.00");
        evaluateOn(0);
        UUID fund = savings(true);
        balances(fund, 5, 8, "1500.00");
        evaluateOn(5);
        evaluateOn(6);
        assertThat(held()).contains(Rank.SILVER);

        goTo(6);
        deleteAccount(fund);
        daily.redoFrom(household, day(5));

        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.IRON), day(0)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
        assertThat(days())
                .containsEntry(day(5), "iron")
                .containsEntry(day(6), "iron")
                .containsEntry(day(3), "skipped");
    }

    @Test
    void redoKeepsWhatTheOtherAccountsEarned() {
        UUID fund = savings(true);
        balances(fund, 0, 8, "1500.00");
        UUID card = card();
        balances(card, 0, 3, "300.00");
        balances(card, 4, 8, "0.00");
        evaluateOn(0);
        UUID extra = savings(false);
        balances(extra, 2, 8, "900000.00");
        evaluateOn(2);
        evaluateOn(4); // the card is paid off: Silver, earned without the extra account
        evaluateOn(6);

        goTo(6);
        deleteAccount(extra);
        daily.redoFrom(household, day(2));

        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.SILVER), day(4)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(4), Optional.of(Rank.SILVER), Change.EARNED, false),
                        new HistoryEntry(day(0), Optional.of(Rank.BRONZE), Change.STARTED, false));
        assertThat(days()).containsEntry(day(3), "skipped").containsEntry(day(5), "skipped");
    }

    @Test
    void redoAfterTheOnlyAccountIsDeletedLeavesNoRankAndNoHistory() {
        UUID fund = savings(true);
        balances(fund, 0, 3, "1500.00");
        evaluateOn(0);
        evaluateOn(3);

        deleteAccount(fund);
        daily.redoFrom(household, day(-10));

        assertThat(ranks.state(household)).isEmpty();
        assertThat(history()).isEmpty();
        assertThat(days()).containsEntry(day(0), "none").containsEntry(day(3), "none");
        assertThat(days().keySet()).allMatch(date -> !date.isBefore(day(0)));
    }

    // The account's stored date can be ahead of the household's day (a time zone change).
    @Test
    void redoFromAFutureDayRedoesToday() {
        UUID everyday = savings(false);
        balances(everyday, 0, 1, "500.00");
        evaluateOn(0);
        UUID fund = savings(true);
        balance(fund, 1, "1500.00");
        evaluateOn(1);

        deleteAccount(fund);
        daily.redoFrom(household, day(2));

        assertThat(ranks.state(household)).contains(new State(Optional.of(Rank.IRON), day(0)));
    }

    @Test
    void aDayStoredAheadOfTodayIsLeftAlone() {
        balance(savings(false), 0, "500.00");
        // 12:30 AM on Sep 2 in New York; still Sep 1 in Los Angeles.
        clock.set(Instant.parse("2026-09-02T04:30:00Z"));
        daily.evaluate(household);
        assertThat(days()).containsOnlyKeys(day(1));

        TestOwner.setTimeZone(jdbc, owner, "America/Los_Angeles");
        daily.evaluate(household);

        assertThat(days()).containsOnlyKeys(day(1));
        assertThat(history()).hasSize(1);
    }

    // The rank rows are the household's: another household's are never read or touched.
    @Test
    void anotherHouseholdsDaysAreUntouched() {
        balance(savings(false), 0, "500.00");
        evaluateOn(0);
        UUID other =
                TestOwner.householdOf(
                        jdbc, TestOwner.createPerson(jdbc, "other@example.com", "Other"));

        assertThat(ranks.lastDays(other, 14)).isEmpty();
        assertThat(ranks.latestDay(other)).isEmpty();
        assertThat(ranks.state(other)).isEmpty();
        assertThat(ranks.history(other, 50)).isEmpty();
        assertThat(ranks.heldBefore(other, Rank.IRON)).isFalse();
        assertThat(ranks.lastDays(household, 14))
                .extracting(TestDays::metPrefix)
                .containsExactly(Optional.of(Rank.IRON));
        assertThat(ranks.heldBefore(household, Rank.IRON)).isTrue();
        assertThat(ranks.heldBefore(household, Rank.BRONZE)).isFalse();
    }

    @Test
    void theJobEvaluatesTheHousehold() {
        balance(savings(false), 0, "500.00");
        goTo(0);

        TestHousehold.runWithNone(daily::run);

        assertThat(held()).contains(Rank.IRON);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void rankDailyRunsOncePerHousehold(CapturedOutput output) {
        TestOwner.addMember(jdbc, household, "member@example.com", "Member");
        balance(savings(false), 0, "500.00");
        goTo(0);

        TestHousehold.runWithNone(daily::run);

        assertThat(
                        jdbc.sql(
                                        "select count(*) from rank_days"
                                                + " where household_id = :h and date = :d")
                                .param("h", household)
                                .param("d", day(0))
                                .query(Long.class)
                                .single())
                .isEqualTo(1);
        assertThat(held()).contains(Rank.IRON);
        // One row and one rank for the household, not one per person in it.
        assertThat(output).doesNotContain("Could not evaluate the daily rank");
    }

    @Test
    void aFailingHouseholdNeverStopsTheJob() {
        balance(savings(false), 0, "500.00");
        TestOwner.setTimeZone(jdbc, owner, "Not/AZone");

        assertThatCode(daily::run).doesNotThrowAnyException();

        assertThat(days()).isEmpty();
    }

    // Review Focus 4: an install that ran M4 gets each old row as statuses. The statements between
    // the migration's backfill markers run against a temporary copy of the old table. The app's
    // database user can't create real tables (ADR 0015), and a temporary table lives on one
    // connection, so everything runs in one transaction and the table goes with it.
    @Test
    void theMigrationTurnsEachQualifyingRankIntoStatuses() throws Exception {
        String migration =
                new String(
                        getClass()
                                .getResourceAsStream("/db/migration/V23__rank_day_statuses.sql")
                                .readAllBytes(),
                        StandardCharsets.UTF_8);
        String backfill =
                migration.substring(
                        migration.indexOf("-- backfill:start"),
                        migration.indexOf("-- backfill:end"));

        Map<LocalDate, List<String>> statuses =
                new TransactionTemplate(transactionManager)
                        .execute(
                                status -> {
                                    jdbc.sql(
                                                    """
                                                    create temporary table legacy_rank_days (
                                                        user_id uuid not null,
                                                        date date not null,
                                                        qualifying_rank text,
                                                        fast_drop_rank text,
                                                        statuses jsonb,
                                                        skipped boolean not null default false
                                                    ) on commit drop
                                                    """)
                                            .update();
                                    legacyRow(day(0), "silver");
                                    legacyRow(day(1), null);
                                    legacyRow(day(2), "legend");
                                    for (String statement : backfill.split(";")) {
                                        String sql =
                                                statement
                                                        .replaceAll("(?m)^--.*$", "")
                                                        .replaceAll(
                                                                "\\brank_days\\b",
                                                                "legacy_rank_days")
                                                        .strip();
                                        if (!sql.isEmpty()) {
                                            jdbc.sql(sql).update();
                                        }
                                    }
                                    Map<LocalDate, List<String>> out = new LinkedHashMap<>();
                                    for (int d = 0; d <= 2; d++) {
                                        out.put(day(d), legacyStatuses(day(d)));
                                    }
                                    return out;
                                });

        assertThat(statuses.get(day(0)))
                .containsExactly(
                        "met", "met", "met", "failed", "failed", "failed", "failed", "failed",
                        "failed");
        assertThat(statuses.get(day(1))).hasSize(9).containsOnly("failed");
        assertThat(statuses.get(day(2))).hasSize(9).containsOnly("met");
    }

    private void legacyRow(LocalDate date, String qualifyingRank) {
        jdbc.sql(
                        "insert into legacy_rank_days (user_id, date, qualifying_rank)"
                                + " values (:u, :date, :rank)")
                .param("u", owner)
                .param("date", date)
                .param("rank", qualifyingRank)
                .update();
    }

    /** One legacy row's statuses in ladder order. */
    private List<String> legacyStatuses(LocalDate date) {
        String text =
                jdbc.sql(
                                "select statuses::text from legacy_rank_days"
                                        + " where user_id = :u and date = :date")
                        .param("u", owner)
                        .param("date", date)
                        .query(String.class)
                        .single();
        JsonNode json = JSON.readTree(text);
        assertThat(json.size()).isEqualTo(Rank.values().length);
        return java.util.Arrays.stream(Rank.values())
                .map(rank -> json.get(rank.key()).asString())
                .toList();
    }
}
