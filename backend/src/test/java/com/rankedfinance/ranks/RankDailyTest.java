package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.common.UserWriteLock;
import com.rankedfinance.ranks.RankRepository.Change;
import com.rankedfinance.ranks.RankRepository.HistoryEntry;
import com.rankedfinance.ranks.RankRepository.State;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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
    UserWriteLock.class
})
class RankDailyTest {

    static final LocalDate START = LocalDate.of(2026, 9, 1);

    @TestConfiguration
    static class Config {
        @Bean
        MovableClock clock() {
            return new MovableClock(Instant.parse("2026-09-01T17:00:00Z"));
        }
    }

    @Autowired RankDaily daily;
    @Autowired RankRepository ranks;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired AccountRepository accounts;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;
    @Autowired MovableClock clock;

    UUID owner;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        owner = TestOwner.create(users);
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
        daily.evaluate(owner);
    }

    private UUID savings(boolean emergencyFund) {
        UUID id =
                accounts.insertManual(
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

    /** The rank each stored day is marked for, oldest first, leaving out days with no mark. */
    private List<String> fastDropDays() {
        return jdbc.sql(
                        "select fast_drop_rank from rank_days"
                                + " where user_id = :u and fast_drop_rank is not null order by date")
                .param("u", owner)
                .query(String.class)
                .list();
    }

    /** 500.00 of groceries in each of the two full months before the test's first day. */
    private void spendingHistory(UUID accountId) {
        for (LocalDate date : List.of(LocalDate.of(2026, 7, 1), LocalDate.of(2026, 8, 10))) {
            UUID id = UUID.randomUUID();
            jdbc.sql(
                            """
                            insert into transactions (id, user_id, account_id,
                              provider_transaction_id, date, amount, currency, pending,
                              description, category_id)
                            values (:id, :u, :a, :p, :date, -500.00, 'USD', false, 'x',
                              (select id from categories where key = 'food.groceries'))
                            """)
                    .param("id", id)
                    .param("u", owner)
                    .param("a", accountId)
                    .param("p", id.toString())
                    .param("date", date)
                    .update();
        }
        monthlyTotals.recompute(owner, Set.of(YearMonth.of(2026, 7), YearMonth.of(2026, 8)));
    }

    private void balance(UUID accountId, int day, String amount) {
        accounts.upsertSnapshot(owner, accountId, day(day), new BigDecimal(amount));
    }

    /** One row per day, the way the snapshot fill leaves them. */
    private void balances(UUID accountId, int fromDay, int toDay, String amount) {
        for (int d = fromDay; d <= toDay; d++) {
            balance(accountId, d, amount);
        }
    }

    /** The stored days, oldest first; "none" for a day that qualified for nothing. */
    private Map<LocalDate, String> days() {
        Map<LocalDate, String> out = new LinkedHashMap<>();
        jdbc.sql(
                        "select date, coalesce(qualifying_rank, 'none') as rank from rank_days"
                                + " where user_id = :u order by date")
                .param("u", owner)
                .query(
                        (rs, i) -> {
                            out.put(rs.getDate("date").toLocalDate(), rs.getString("rank"));
                            return null;
                        })
                .list();
        return out;
    }

    private Optional<Rank> held() {
        return ranks.state(owner).orElseThrow().rank();
    }

    private List<HistoryEntry> history() {
        return ranks.history(owner, 50);
    }

    private void deleteRankRows() {
        for (String table : List.of("rank_history", "rank_state", "rank_days")) {
            jdbc.sql("delete from " + table + " where user_id = :u").param("u", owner).update();
        }
    }

    @Test
    void theFirstRunSetsTheRankAtOnce() {
        balance(savings(false), 0, "500.00");

        evaluateOn(0);

        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.IRON), day(0)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
        assertThat(days()).containsExactly(Map.entry(day(0), "iron"));
    }

    @Test
    void aFirstRunWithNoAccountsWritesNoStateOrHistory() {
        evaluateOn(0);

        assertThat(ranks.state(owner)).isEmpty();
        assertThat(history()).isEmpty();
        assertThat(days()).containsExactly(Map.entry(day(0), "none"));
    }

    @Test
    void theFirstAccountStartsTheRankAtOnce() {
        evaluateOn(0); // the job runs before the owner links anything
        evaluateOn(1);

        balance(savings(true), 2, "1500.00");
        evaluateOn(2);

        // No 14-day wait, and no "started with nothing" row before it.
        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.SILVER), day(2)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(2), Optional.of(Rank.SILVER), Change.STARTED, false));
    }

    @Test
    void sameDayHistoryIsNewestWrittenFirst() {
        for (Rank rank : Rank.values()) {
            ranks.addHistory(owner, day(0), Optional.of(rank), Change.EARNED, false);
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
    // the whole first day the rank is whatever today's numbers qualify for, with no 14-day wait.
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
        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.SILVER), day(0)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(0), Optional.of(Rank.SILVER), Change.STARTED, false));
    }

    @Test
    void theFirstRankCanGoDownOnItsFirstDayToo() {
        balance(savings(true), 0, "1500.00");
        evaluateOn(0);
        assertThat(held()).contains(Rank.SILVER);

        balance(card(), 0, "800.00"); // later the same day
        evaluateOn(0);

        // Not a drop: the day's setup just isn't finished.
        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.BRONZE), day(0)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(0), Optional.of(Rank.BRONZE), Change.STARTED, false));
    }

    @Test
    void fromTheSecondDayAnImprovementTakesFourteenDays() {
        balance(savings(false), 0, "500.00");
        evaluateOn(0);

        UUID fund = savings(true);
        for (int d = 1; d <= 13; d++) {
            balance(fund, d, "25000.00");
            evaluateOn(d);
            assertThat(held()).as("day %d", d).contains(Rank.IRON);
        }
        balance(fund, 14, "25000.00");
        evaluateOn(14);

        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.SILVER), day(14)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(14), Optional.of(Rank.SILVER), Change.EARNED, false),
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
    }

    @Test
    void theFirstDayEndsAtTheOwnersMidnight() {
        balance(savings(true), 0, "1500.00");
        evaluateOn(0);

        balance(card(), 1, "800.00");
        evaluateOn(1);

        // The next day the usual rules apply: a real drop, with its own row.
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(1), Optional.of(Rank.BRONZE), Change.DROPPED, false),
                        new HistoryEntry(day(0), Optional.of(Rank.SILVER), Change.STARTED, false));
    }

    @Test
    void aFirstDayThatEndsWithNoAccountHasNoRankAndNoHistory() {
        UUID checking = savings(false);
        balance(checking, 0, "500.00");
        evaluateOn(0);
        assertThat(held()).contains(Rank.IRON);

        accounts.setClosedOn(owner, checking, day(0)); // added by mistake and closed again
        evaluateOn(0);

        assertThat(ranks.state(owner)).isEmpty();
        assertThat(history()).isEmpty();

        // The next account starts the rank afresh, at once.
        balance(savings(true), 1, "1500.00");
        evaluateOn(1);
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(1), Optional.of(Rank.SILVER), Change.STARTED, false));
    }

    // A rank earned and then lost on one date (not the first day) keeps both rows, in order.
    @Test
    void aRankEarnedAndLostOnOneDayReadsInOrder() {
        UUID savings = savings(false);
        balance(savings, 0, "1500.00");
        evaluateOn(0); // started at Iron
        markEmergencyFund(savings);
        for (int d = 1; d <= 14; d++) {
            evaluateOn(d);
        }
        assertThat(held()).contains(Rank.SILVER);

        balance(card(), 14, "800.00"); // later the same day
        evaluateOn(14);

        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(14), Optional.of(Rank.BRONZE), Change.DROPPED, false),
                        new HistoryEntry(day(14), Optional.of(Rank.SILVER), Change.EARNED, false),
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
    }

    @Test
    void aGapWithNoSnapshotRowsStillStoresEveryDay() {
        balance(savings(true), 1, "1500.00");
        evaluateOn(1);
        assertThat(held()).contains(Rank.SILVER);

        // Down for days 2 to 6, and the snapshot fill never ran for them or for today either:
        // the missed days repeat day 1, and today reads the latest balance.
        evaluateOn(7);

        assertThat(days().values()).hasSize(7).containsOnly("silver");
        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.SILVER), day(1)));
        assertThat(history()).hasSize(1);
    }

    @Test
    void replayRefusesAUserWhoHasRankRows() {
        balance(savings(false), 0, "500.00");
        evaluateOn(0);

        assertThatThrownBy(() -> daily.replay(owner, day(0), day(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Replay needs a user who has never had a rank.");

        assertThat(days()).containsExactly(Map.entry(day(0), "iron"));
        assertThat(history()).hasSize(1);
    }

    // Before the first account, the daily job stores days that qualify for nothing. They are not
    // a rank, so a replay over those days writes them again (the demo seed relies on this).
    @Test
    void replayRewritesUnrankedDaysInsideItsRange() {
        evaluateOn(0);
        evaluateOn(1);
        balances(savings(false), 0, 1, "500.00");

        daily.replay(owner, day(0), day(1));

        assertThat(days()).containsExactly(Map.entry(day(0), "iron"), Map.entry(day(1), "iron"));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
    }

    @Test
    void replayRefusesStoredDaysOutsideItsRange() {
        evaluateOn(0);
        balances(savings(false), 1, 2, "500.00");

        assertThatThrownBy(() -> daily.replay(owner, day(1), day(2)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(days()).containsExactly(Map.entry(day(0), "none"));
        assertThat(history()).isEmpty();
    }

    @Test
    void fourteenDaysEarnsTheNextRank() {
        UUID savings = savings(false);
        balance(savings, 0, "1500.00");
        balance(card(), 0, "300.00");
        evaluateOn(0);
        assertThat(held()).contains(Rank.IRON);

        markEmergencyFund(savings); // from day 1 on, the day's numbers are Bronze
        for (int d = 1; d <= 13; d++) {
            evaluateOn(d);
            assertThat(held()).as("day %d", d).contains(Rank.IRON);
        }
        evaluateOn(14);

        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.BRONZE), day(14)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(14), Optional.of(Rank.BRONZE), Change.EARNED, false),
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));
    }

    @Test
    void runningTwiceInADayCountsOneDay() {
        UUID savings = savings(false);
        balance(savings, 0, "1500.00");
        balance(card(), 0, "300.00");
        evaluateOn(0);
        markEmergencyFund(savings);
        for (int d = 1; d <= 13; d++) {
            evaluateOn(d);
            evaluateOn(d);
        }

        // 26 runs, 13 days: one short of Bronze.
        assertThat(days()).hasSize(14);
        assertThat(held()).contains(Rank.IRON);
        assertThat(history()).hasSize(1);

        evaluateOn(14);
        State afterOne = ranks.state(owner).orElseThrow();
        List<HistoryEntry> historyAfterOne = history();
        evaluateOn(14);

        assertThat(afterOne.rank()).contains(Rank.BRONZE);
        assertThat(ranks.state(owner)).contains(afterOne);
        assertThat(history()).isEqualTo(historyAfterOne);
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
        users.updateTimeZone(owner, "America/Los_Angeles");
        balance(savings(false), 0, "500.00");
        // 11:30 PM on Dec 6 in Los Angeles; the server's UTC date is already Dec 7.
        clock.set(Instant.parse("2026-12-07T07:30:00Z"));

        daily.evaluate(owner);

        assertThat(days()).containsExactly(Map.entry(LocalDate.of(2026, 12, 6), "iron"));
        assertThat(ranks.state(owner).orElseThrow().since()).isEqualTo(LocalDate.of(2026, 12, 6));
        assertThat(ranks.latestDay(owner)).contains(LocalDate.of(2026, 12, 6));
    }

    // After downtime the transactions for the missed days may not have synced yet, so those days
    // can't be judged. They repeat the last stored day; only today is worked out from the numbers.
    @Test
    void missedDaysRepeatTheLastStoredDay() {
        UUID savings = savings(true);
        spendingHistory(savings); // 500.00 a month, so Gold asks for 1,500.00
        balance(savings, 1, "1500.00");
        evaluateOn(1);
        assertThat(held()).contains(Rank.GOLD);

        // Down for days 2 to 20. The balances written for those days would be Iron's.
        balances(savings, 2, 21, "400.00");
        evaluateOn(21);

        Map<LocalDate, String> expected = new LinkedHashMap<>();
        for (int d = 1; d <= 20; d++) {
            expected.put(day(d), "gold");
        }
        expected.put(day(21), "iron"); // today is evaluated for real
        assertThat(days()).isEqualTo(expected);
        // Nothing is dated in the gap: Gold is kept, and today is its first day below.
        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.GOLD), day(1)));
        assertThat(history())
                .containsExactly(
                        new HistoryEntry(day(1), Optional.of(Rank.GOLD), Change.STARTED, false));
    }

    @Test
    void missedDaysNeverEarnARank() {
        UUID savings = savings(true);
        UUID card = card();
        balances(card, 0, 33, "300.00");
        balance(savings, 0, "500.00");
        evaluateOn(0);

        // Down for days 1 to 19, with Bronze's balance on every one of them.
        balances(savings, 1, 33, "1500.00");
        evaluateOn(20);

        assertThat(days().values()).startsWith("iron").endsWith("iron", "bronze").hasSize(21);
        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.IRON), day(0)));
        assertThat(history()).hasSize(1);

        // Day 20 was the first day that counted, so Bronze arrives on day 33.
        for (int d = 21; d <= 32; d++) {
            evaluateOn(d);
        }
        assertThat(held()).contains(Rank.IRON);
        evaluateOn(33);
        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.BRONZE), day(33)));
    }

    @Test
    void aStreakStoredBeforeAGapCarriesThroughIt() {
        UUID savings = savings(true);
        UUID card = card();
        balances(card, 0, 20, "300.00");
        balance(savings, 0, "500.00");
        evaluateOn(0);
        balances(savings, 1, 20, "1500.00");
        evaluateOn(1); // the last stored day is Bronze's first

        evaluateOn(20);

        // Days 2 to 19 repeat day 1, so the fourteenth Bronze day is day 14, and it is dated there.
        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.BRONZE), day(14)));
        assertThat(history().getFirst())
                .isEqualTo(
                        new HistoryEntry(day(14), Optional.of(Rank.BRONZE), Change.EARNED, false));
        assertThat(history()).hasSize(2);
    }

    @Test
    void aMarkedDayIsRepeatedWithItsMark() {
        balance(savings(true), 0, "1500.00");
        evaluateOn(0);
        balance(card(), 1, "800.00");
        evaluateOn(1);

        evaluateOn(5);

        assertThat(fastDropDays()).hasSize(5).containsOnly("silver");
        assertThat(held()).contains(Rank.BRONZE);
    }

    // The emergency fund under Bronze's line is not high-interest debt: nothing is lost that day.
    @Test
    void aShortEmergencyFundForADayKeepsTheRank() {
        UUID savings = savings(true);
        balance(savings, 0, "1500.00");
        evaluateOn(0);
        assertThat(held()).contains(Rank.SILVER);

        balance(savings, 1, "400.00");
        evaluateOn(1);

        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.SILVER), day(0)));
        assertThat(history()).hasSize(1);
        assertThat(days()).containsEntry(day(1), "iron");
    }

    @Test
    void aNewHighInterestCardDropsSilverTheSameDay() {
        balance(savings(true), 0, "1500.00");
        evaluateOn(0);
        assertThat(held()).contains(Rank.SILVER);

        balance(card(), 1, "800.00");
        evaluateOn(1);

        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.BRONZE), day(1)));
        assertThat(history().getFirst())
                .isEqualTo(
                        new HistoryEntry(day(1), Optional.of(Rank.BRONZE), Change.DROPPED, false));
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
        // Not known to be high-interest, so no day is marked.
        assertThat(fastDropDays()).isEmpty();
        assertThat(ranks.lastDays(owner, 1))
                .containsExactly(RankBuffer.Day.of(Optional.of(Rank.BRONZE)));

        balance(loan, 14, "9000.00");
        evaluateOn(14);

        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.BRONZE), day(14)));
        assertThat(history().getFirst())
                .isEqualTo(
                        new HistoryEntry(day(14), Optional.of(Rank.BRONZE), Change.DROPPED, false));
    }

    @Test
    void enteringAHighAprDropsSilverThatDay() {
        balance(savings(true), 0, "1500.00");
        evaluateOn(0);
        UUID loan = loanWithNoApr();
        balance(loan, 1, "9000.00");
        evaluateOn(1);
        assertThat(held()).contains(Rank.SILVER);

        jdbc.sql("update accounts set apr = 12.000 where id = :id").param("id", loan).update();
        balance(loan, 2, "9000.00");
        evaluateOn(2);

        assertThat(ranks.state(owner)).contains(new State(Optional.of(Rank.BRONZE), day(2)));
        // Known high-interest debt: the day is stored marked for Silver.
        assertThat(ranks.lastDays(owner, 1))
                .containsExactly(
                        new RankBuffer.Day(Optional.of(Rank.BRONZE), Optional.of(Rank.SILVER)));
    }

    @Test
    void earningARankBackIsAComeback() {
        balance(savings(true), 0, "1500.00");
        evaluateOn(0); // started at Silver
        UUID card = card();
        balance(card, 1, "800.00");
        evaluateOn(1); // dropped to Bronze

        balance(card, 2, "0.00"); // paid off
        for (int d = 2; d <= 14; d++) {
            evaluateOn(d);
            assertThat(held()).as("day %d", d).contains(Rank.BRONZE);
        }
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
        balances(savings, 1, 20, "1500.00"); // Bronze from day 14
        balances(savings, 21, 40, "400.00"); // 14 days below: Iron again on day 34
        for (int d = 0; d <= 40; d++) {
            if (d >= 5 && d <= 9 || d == 33 || d == 34) {
                continue; // the app was down; the balances didn't change, so repeating is right
            }
            evaluateOn(d);
        }
        Map<LocalDate, String> dailyDays = days();
        Optional<State> dailyState = ranks.state(owner);
        List<HistoryEntry> dailyHistory = history();
        assertThat(dailyHistory)
                .containsExactly(
                        new HistoryEntry(day(34), Optional.of(Rank.IRON), Change.DROPPED, false),
                        new HistoryEntry(day(14), Optional.of(Rank.BRONZE), Change.EARNED, false),
                        new HistoryEntry(day(0), Optional.of(Rank.IRON), Change.STARTED, false));

        deleteRankRows();
        daily.replay(owner, day(0), day(40));

        assertThat(days()).isEqualTo(dailyDays);
        assertThat(ranks.state(owner)).isEqualTo(dailyState);
        assertThat(history()).isEqualTo(dailyHistory);
    }

    @Test
    void aDayStoredAheadOfTodayIsLeftAlone() {
        balance(savings(false), 0, "500.00");
        // 12:30 AM on Sep 2 in New York; still Sep 1 in Los Angeles.
        clock.set(Instant.parse("2026-09-02T04:30:00Z"));
        daily.evaluate(owner);
        assertThat(days()).containsOnlyKeys(day(1));

        users.updateTimeZone(owner, "America/Los_Angeles");
        daily.evaluate(owner);

        assertThat(days()).containsOnlyKeys(day(1));
        assertThat(history()).hasSize(1);
    }

    // v1 allows one user row (users_single_owner), so "another user" is an id with no rows.
    @Test
    void anotherUsersDaysAreUntouched() {
        balance(savings(false), 0, "500.00");
        evaluateOn(0);
        UUID other = UUID.randomUUID();

        assertThat(ranks.lastDays(other, 14)).isEmpty();
        assertThat(ranks.latestDay(other)).isEmpty();
        assertThat(ranks.state(other)).isEmpty();
        assertThat(ranks.history(other, 50)).isEmpty();
        assertThat(ranks.heldBefore(other, Rank.IRON)).isFalse();
        assertThat(ranks.lastDays(owner, 14))
                .containsExactly(RankBuffer.Day.of(Optional.of(Rank.IRON)));
        assertThat(ranks.heldBefore(owner, Rank.IRON)).isTrue();
        assertThat(ranks.heldBefore(owner, Rank.BRONZE)).isFalse();
    }

    @Test
    void theJobEvaluatesTheOwner() {
        balance(savings(false), 0, "500.00");
        goTo(0);

        daily.run();

        assertThat(held()).contains(Rank.IRON);
    }

    @Test
    void aFailingUserNeverStopsTheJob() {
        balance(savings(false), 0, "500.00");
        users.updateTimeZone(owner, "Not/AZone");

        assertThatCode(daily::run).doesNotThrowAnyException();

        assertThat(days()).isEmpty();
    }
}
