package com.rankedfinance.ranks;

import static com.rankedfinance.ranks.RankFactsBuilder.aBronzePerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aGoldPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aPlatinumPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aSilverPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.anIronPerson;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.categories.StarterData;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Each rank's pace from the last six complete months of snapshots. Today's facts are built by hand
 * (the service takes them as given); the history is real rows in Postgres. Reads only, so each test
 * runs in a transaction that is rolled back.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    TestcontainersConfiguration.class,
    RankPaceService.class,
    RankFactsRepository.class,
    RankDefinitions.class,
    CategoryRepository.class,
    StarterData.class,
    AccountRepository.class,
    UserRepository.class,
    com.rankedfinance.user.HouseholdRepository.class,
    HouseholdWriteLock.class
})
class RankPaceServiceTest {

    /** The six complete months are June through November 2026. */
    static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    @Autowired RankPaceService pace;
    @Autowired RankDefinitions definitions;
    @Autowired StarterData starterData;
    @Autowired AccountRepository accounts;
    @Autowired JdbcClient jdbc;

    UUID owner;

    @BeforeEach
    void setUp() {
        // Other test classes truncate every table, so load again rather than rely on startup.
        starterData.load();
        definitions.load();
        owner = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, owner));
    }

    @Test
    void emergencyFundPace() {
        // Up 1,000.00 a month over four complete months.
        emergencyFund("2026-08-31", "2000.00", "2026-09-30", "3000.00");
        UUID fund = lastEmergencyFund;
        snapshot(fund, "2026-10-31", "4000.00");
        snapshot(fund, "2026-11-30", "5000.00");

        // Gold asks for 3 x 3,000.00 = 9,000.00; 4,000.00 to go at 1,000.00 a month.
        Map<Rank, Projection> result =
                project(aSilverPerson().spending("3000.00").emergencyFund("5000.00"), "5000.00");

        assertThat(result.get(Rank.GOLD))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(4)));
        assertThat(result.get(Rank.GOLD).projectedOn()).isEqualTo(LocalDate.of(2027, 4, 11));
    }

    @Test
    void tooLittleHistoryIsUnknown() {
        // Only November is complete; December has barely started.
        emergencyFund("2026-11-30", "200.00", "2026-12-10", "500.00");

        // Iron only: short of Bronze, and a 24% card keeps Silver out of reach too.
        Map<Rank, Projection> result =
                project(
                        anIronPerson()
                                .emergencyFund("500.00")
                                .spending("3000.00")
                                .debt(DebtType.CARD, "800.00", "24.000"),
                        "500.00");

        assertThat(result.get(Rank.IRON).outcome()).isEqualTo(ProjectionOutcome.REACHED);
        for (Rank rank : Rank.values()) {
            if (rank != Rank.IRON) {
                assertThat(result.get(rank))
                        .as("%s", rank)
                        .isEqualTo(new Projection(ProjectionOutcome.UNKNOWN, null));
            }
        }
    }

    /** The guard on the 500 ms rule: the balance read starts at the first of the month-ends. */
    @Test
    void readsOnlyTheWindow() {
        RankPaceService.Window window = RankPaceService.window(TODAY);

        assertThat(window.monthEnds())
                .containsExactly(
                        LocalDate.of(2026, 6, 30),
                        LocalDate.of(2026, 7, 31),
                        LocalDate.of(2026, 8, 31),
                        LocalDate.of(2026, 9, 30),
                        LocalDate.of(2026, 10, 31),
                        LocalDate.of(2026, 11, 30));
        assertThat(window.from()).isAfterOrEqualTo(TODAY.minusMonths(7));
        assertThat(window.from()).isEqualTo(LocalDate.of(2026, 6, 30));
        assertThat(window.to()).isEqualTo(TODAY);
    }

    @Test
    void oldSnapshotsDontChangeThePace() {
        emergencyFund("2026-08-31", "2000.00", "2026-09-30", "3000.00");
        UUID fund = lastEmergencyFund;
        snapshot(fund, "2026-10-31", "4000.00");
        snapshot(fund, "2026-11-30", "5000.00");
        // Three years old, and the month-end just before the six complete months (still within
        // seven months of today). Read as the first month-end, either would make the pace
        // negative.
        snapshot(fund, "2023-11-30", "1000000.00");
        snapshot(fund, "2026-05-31", "100000.00");

        Map<Rank, Projection> result =
                project(aSilverPerson().spending("3000.00").emergencyFund("5000.00"), "5000.00");

        assertThat(result.get(Rank.GOLD))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(4)));
    }

    @Test
    void reachedRanksHaveNoDate() {
        emergencyFund("2026-10-31", "1000.00", "2026-11-30", "1000.00");

        Map<Rank, Projection> result = project(aBronzePerson().spending("3000.00"), "1000.00");

        assertThat(result.get(Rank.IRON))
                .isEqualTo(new Projection(ProjectionOutcome.REACHED, null));
        assertThat(result.get(Rank.BRONZE))
                .isEqualTo(new Projection(ProjectionOutcome.REACHED, null));
    }

    @Test
    void silverPaceIsTheDropInDebtsOverTheLimit() {
        emergencyFund("2026-09-30", "1000.00", "2026-11-30", "1000.00");
        // A 24% loan falling 1,000.00 a month; 2,000.00 left today.
        UUID loan = debt(DebtType.OTHER, "24.000", "2026-09-30", "4000.00");
        snapshot(loan, "2026-10-31", "3000.00");
        snapshot(loan, "2026-11-30", "2000.00");

        Map<Rank, Projection> result =
                project(
                        anIronPerson()
                                .emergencyFund("1000.00")
                                .debt(DebtType.OTHER, "2000.00", "24.000"),
                        "1000.00");

        assertThat(result.get(Rank.SILVER))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(2)));
    }

    @Test
    void aGrowingDebtIsNoPace() {
        emergencyFund("2026-10-31", "1000.00", "2026-11-30", "1000.00");
        UUID loan = debt(DebtType.OTHER, "24.000", "2026-10-31", "2000.00");
        snapshot(loan, "2026-11-30", "2500.00");

        Map<Rank, Projection> result =
                project(
                        anIronPerson()
                                .emergencyFund("1000.00")
                                .debt(DebtType.OTHER, "2500.00", "24.000"),
                        "1000.00");

        assertThat(result.get(Rank.SILVER).outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
        assertThat(result.get(Rank.LEGEND).outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
    }

    @Test
    void goldWithNoSpendingHistoryIsUnknown() {
        emergencyFund("2026-10-31", "2000.00", "2026-11-30", "3000.00");

        Map<Rank, Projection> result = project(aSilverPerson().emergencyFund("3000.00"), "3000.00");

        assertThat(result.get(Rank.GOLD).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
    }

    @Test
    void platinumWithNoDebtIsReachedWhateverWasInvested() {
        // Gold met and no debts: investing 1,000.00 of 20,000.00 no longer matters.
        emergencyFund("2026-10-31", "9000.00", "2026-11-30", "9000.00");

        Map<Rank, Projection> result = project(aGoldPerson(), "9000.00");

        assertThat(result.get(Rank.PLATINUM).outcome()).isEqualTo(ProjectionOutcome.REACHED);
    }

    @Test
    void platinumDateIsItsDebtPart() {
        // A 6% loan (over the 5% cover rate) falling 1,000.00 a month with 3,000.00 left: three
        // months away, whatever was invested.
        emergencyFund("2026-10-31", "9000.00", "2026-11-30", "9000.00");
        UUID loan = debt(DebtType.AUTO, "6.000", "2026-10-31", "4000.00");
        snapshot(loan, "2026-11-30", "3000.00");

        Map<Rank, Projection> result =
                project(aGoldPerson().debt(loan, DebtType.AUTO, "3000.00", "6.000"), "9000.00");

        assertThat(result.get(Rank.PLATINUM))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(3)));
    }

    @Test
    void platinumWithNoIncomeIsReached() {
        emergencyFund("2026-10-31", "9000.00", "2026-11-30", "9000.00");

        Map<Rank, Projection> result = project(aGoldPerson(), "9000.00");

        assertThat(result.get(Rank.PLATINUM).outcome()).isEqualTo(ProjectionOutcome.REACHED);
    }

    @Test
    void diamondAddsTheMonthlyChangeInCash() {
        // Cash (the emergency fund) up 2,000.00 a month and nothing invested: Diamond asks for
        // 36,000.00, 22,000.00 away, so eleven months.
        emergencyFund("2026-09-30", "10000.00", "2026-10-31", "12000.00");
        snapshot(lastEmergencyFund, "2026-11-30", "14000.00");

        Map<Rank, Projection> result =
                project(
                        aPlatinumPerson()
                                .emergencyFund("14000.00")
                                .spendingWithoutDebtPayments("3000.00")
                                .investedAssets("14000.00"),
                        "14000.00");

        assertThat(result.get(Rank.DIAMOND))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(11)));
    }

    @Test
    void investedBalancesGrowAtTheStoredRate() {
        // 50,000.00 invested and 9,000.00 in cash, neither adding anything. Only the invested part
        // grows, at 7% a year: Master (108,000.00) in 122 months, Legend (900,000.00) in 511.
        emergencyFund("2026-10-31", "9000.00", "2026-11-30", "9000.00");
        UUID brokerage = account(AccountKind.INVESTMENT);
        snapshot(brokerage, "2026-10-31", "50000.00");
        snapshot(brokerage, "2026-11-30", "50000.00");
        snapshot(brokerage, "2026-12-10", "50000.00");

        Map<Rank, Projection> result =
                project(
                        aPlatinumPerson()
                                .spendingWithoutDebtPayments("3000.00")
                                .investedAssets("59000.00"),
                        "9000.00");

        assertThat(result.get(Rank.DIAMOND).outcome()).isEqualTo(ProjectionOutcome.REACHED);
        assertThat(result.get(Rank.MASTER))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(122)));
        assertThat(result.get(Rank.LEGEND))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(511)));
    }

    @Test
    void aHigherGrowthRateIsNeverLater() {
        // The same 50,000.00 invested at each rate: a hopeful rate is never later. Master
        // (108,000.00) is about ten years out, inside the 50-year horizon at every rate.
        emergencyFund("2026-10-31", "9000.00", "2026-11-30", "9000.00");
        UUID brokerage = account(AccountKind.INVESTMENT);
        snapshot(brokerage, "2026-10-31", "50000.00");
        snapshot(brokerage, "2026-11-30", "50000.00");
        snapshot(brokerage, "2026-12-10", "50000.00");
        snapshot(lastEmergencyFund, TODAY.toString(), "9000.00");
        RankFacts today =
                aPlatinumPerson()
                        .spendingWithoutDebtPayments("3000.00")
                        .investedAssets("59000.00")
                        .build();
        RankResult result = RankEvaluator.evaluate(today, definitions.rules());

        LocalDate lower =
                pace.project(
                                TestOwner.householdOf(jdbc, owner),
                                today,
                                result,
                                TODAY,
                                new BigDecimal("0.05"))
                        .get(Rank.MASTER)
                        .projectedOn();
        LocalDate seven =
                pace.project(
                                TestOwner.householdOf(jdbc, owner),
                                today,
                                result,
                                TODAY,
                                new BigDecimal("0.07"))
                        .get(Rank.MASTER)
                        .projectedOn();
        LocalDate higher =
                pace.project(
                                TestOwner.householdOf(jdbc, owner),
                                today,
                                result,
                                TODAY,
                                new BigDecimal("0.09"))
                        .get(Rank.MASTER)
                        .projectedOn();

        assertThat(higher).isBefore(seven);
        assertThat(seven).isBefore(lower);
    }

    @Test
    void aDebtAddedLastMonthDoesntReadAsGrowth() {
        emergencyFund("2026-09-30", "9000.00", "2026-11-30", "9000.00");
        // An older 24% loan paid down 1,000.00 a month, 2,000.00 left.
        UUID older = debt(DebtType.OTHER, "24.000", "2026-09-30", "4000.00");
        snapshot(older, "2026-10-31", "3000.00");
        snapshot(older, "2026-11-30", "2000.00");
        // A 24% loan entered by hand last month. Read from 0 at the first month-end, it would make
        // the debts look like they grew 1,500.00 a month.
        UUID newer = debt(DebtType.OTHER, "24.000", "2026-11-30", "5000.00");

        // 7,000.00 in the way of Silver and Platinum, falling 1,000.00 a month: seven months.
        Map<Rank, Projection> result =
                project(
                        aGoldPerson()
                                .debt(older, DebtType.OTHER, "2000.00", "24.000")
                                .debt(newer, DebtType.OTHER, "5000.00", "24.000"),
                        "9000.00");

        assertThat(result.get(Rank.SILVER))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(7)));
        assertThat(result.get(Rank.PLATINUM))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(7)));
    }

    @Test
    void aSavingsAccountAddedLastMonthDoesntMakeGoldEarlier() {
        // The older fund grows 1,000.00 a month.
        emergencyFund("2026-08-31", "2000.00", "2026-09-30", "3000.00");
        UUID fund = lastEmergencyFund;
        snapshot(fund, "2026-10-31", "4000.00");
        snapshot(fund, "2026-11-30", "5000.00");
        // A savings account marked as emergency fund, first seen at the last month-end.
        UUID savings = account(AccountKind.CASH);
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", savings)
                .update();
        snapshot(savings, "2026-11-30", "3000.00");
        snapshot(savings, TODAY.toString(), "3000.00");

        // Gold asks for 3 x 5,000.00 = 15,000.00; 7,000.00 to go at 1,000.00 a month. Counting
        // the new account as growth would make it 2,000.00 a month and four months.
        Map<Rank, Projection> result =
                project(aSilverPerson().spending("5000.00").emergencyFund("8000.00"), "5000.00");

        assertThat(result.get(Rank.GOLD))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(7)));
    }

    /**
     * Pins the kept behaviour: Platinum's debt total is judged afresh at each month-end, so a
     * low-rate loan leaves it at the month-end where savings beyond Gold's target first cover it.
     * Its leaving reads as paydown.
     */
    @Test
    void platinumIsPacedOnTheDebtsInItsWayToday() {
        // Gold asks for 9,000.00. At Oct 31 the fund covers nothing beyond that; at Nov 30 it has
        // 2,000.00 spare, enough to cover the 3% loan.
        emergencyFund("2026-10-31", "9000.00", "2026-11-30", "11000.00");
        UUID lowRate = debt(DebtType.AUTO, "3.000", "2026-10-31", "2000.00");
        snapshot(lowRate, "2026-11-30", "2000.00");
        // A 6% loan (over the 5% cover rate) falling 1,000.00 a month, 3,000.00 left.
        UUID loan = debt(DebtType.AUTO, "6.000", "2026-10-31", "4000.00");
        snapshot(loan, "2026-11-30", "3000.00");

        Map<Rank, Projection> result =
                project(
                        aPlatinumPerson()
                                .emergencyFund("11000.00")
                                .debt(lowRate, DebtType.AUTO, "2000.00", "3.000")
                                .debt(loan, DebtType.AUTO, "3000.00", "6.000"),
                        "11000.00");

        // Today the 3% loan is covered, so only the 6% loan is in the way. Its pace is 1,000.00 a
        // month, so today's 3,000.00 takes three months. (Judging each month-end afresh would let
        // the loan's covering read as a 3,000.00 drop and say one month.)
        assertThat(result.get(Rank.PLATINUM))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(3)));
    }

    @Test
    void noAccountAtBothEndsOfTheWindowIsUnknown() {
        // One fund seen only at Oct 31, another only at Nov 30: nothing to pace.
        emergencyFund("2026-10-31", "500.00", "2026-10-31", "500.00");
        UUID later = account(AccountKind.CASH);
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", later)
                .update();
        snapshot(later, "2026-11-30", "600.00");

        Map<Rank, Projection> result =
                project(anIronPerson().emergencyFund("600.00").spending("3000.00"), "0.00");

        assertThat(result.get(Rank.BRONZE))
                .isEqualTo(new Projection(ProjectionOutcome.UNKNOWN, null));
    }

    // --- helpers ---

    private UUID lastEmergencyFund;

    /**
     * Today's facts from the builder and the evaluator; {@code fundToday} is written as today's
     * emergency fund snapshot, so the history and today agree.
     */
    private Map<Rank, Projection> project(RankFactsBuilder facts, String fundToday) {
        if (lastEmergencyFund != null) {
            snapshot(lastEmergencyFund, TODAY.toString(), fundToday);
        }
        RankFacts today = facts.build();
        RankResult result = RankEvaluator.evaluate(today, definitions.rules());
        return pace.project(
                TestOwner.householdOf(jdbc, owner), today, result, TODAY, new BigDecimal("0.07"));
    }

    /** A marked emergency fund cash account with two snapshots. */
    private void emergencyFund(String date1, String balance1, String date2, String balance2) {
        UUID id = account(AccountKind.CASH);
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", id)
                .update();
        snapshot(id, date1, balance1);
        snapshot(id, date2, balance2);
        lastEmergencyFund = id;
    }

    private UUID account(AccountKind kind) {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, owner),
                owner,
                new NewManualAccount(
                        "Account", null, null, kind, "USD", null, null, UpdateReminder.MONTHLY));
    }

    private UUID debt(DebtType type, String apr, String date, String balance) {
        UUID id =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        new NewManualAccount(
                                "Debt",
                                null,
                                null,
                                AccountKind.DEBT,
                                "USD",
                                new BigDecimal(apr),
                                null,
                                UpdateReminder.MONTHLY,
                                type));
        snapshot(id, date, balance);
        return id;
    }

    private void snapshot(UUID accountId, String date, String balance) {
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, owner),
                accountId,
                LocalDate.parse(date),
                new BigDecimal(balance));
    }
}
