package com.rankedfinance.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.ValuationSource;
import com.rankedfinance.demo.DemoData.Account;
import com.rankedfinance.demo.DemoData.Flow;
import com.rankedfinance.demo.DemoData.Transaction;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DemoPersonaTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 5);

    static DemoData data;

    /** What the generator meant to spend in each month, refunds netted. */
    static Map<YearMonth, BigDecimal> spendingByMonth;

    @BeforeAll
    static void generate() {
        data = DemoPersona.generate(42, TODAY, 10);
        spendingByMonth =
                data.transactions().stream()
                        .filter(t -> t.flow() == Flow.SPENDING)
                        .collect(
                                Collectors.groupingBy(
                                        t -> YearMonth.from(t.date()),
                                        TreeMap::new,
                                        Collectors.reducing(
                                                BigDecimal.ZERO,
                                                t -> t.amount().negate(),
                                                BigDecimal::add)));
    }

    private static Account account(String key) {
        return data.accounts().stream().filter(a -> a.key().equals(key)).findFirst().orElseThrow();
    }

    private static BigDecimal balanceAt(Account account, LocalDate date) {
        return account.balances().floorEntry(date).getValue();
    }

    @Test
    void sameSeedSameData() {
        assertThat(DemoPersona.generate(42, TODAY, 10)).isEqualTo(data);
        assertThat(DemoPersona.generate(7, TODAY, 10)).isNotEqualTo(data);
    }

    @Test
    void tenYearsIsAboutFiftyThousandTransactions() {
        assertThat(data.transactions()).hasSizeBetween(45_000, 55_000);
        assertThat(data.transactions().stream().map(Transaction::sourceId).distinct())
                .hasSize(data.transactions().size());
        assertThat(data.transactions())
                .allSatisfy(
                        t -> {
                            assertThat(t.date()).isAfter(TODAY.minusYears(10).minusDays(1));
                            assertThat(t.date()).isBeforeOrEqualTo(TODAY);
                            assertThat(t.amount().scale()).isEqualTo(2);
                            assertThat(t.amount().signum()).isNotZero();
                        });
    }

    @Test
    void seventeenAccounts() {
        assertThat(data.accounts()).hasSize(17);
        assertThat(data.accounts().stream().map(Account::key).distinct()).hasSize(17);
        assertThat(data.accounts().stream().filter(Account::hidden))
                .singleElement()
                .satisfies(a -> assertThat(balanceAt(a, TODAY)).isEqualByComparingTo("3.00"));
        assertThat(data.accounts().stream().filter(a -> a.closedOn() != null))
                .singleElement()
                .satisfies(a -> assertThat(a.closedOn().getYear()).isEqualTo(2021));
        // Daily snapshots: about 55,000 rows across the accounts.
        int snapshots = data.accounts().stream().mapToInt(a -> a.balances().size()).sum();
        assertThat(snapshots).isBetween(45_000, 56_000);
    }

    @Test
    void homeIsWorthAboutFourTwentyKAndLinkedToTheMortgage() {
        Account home = account("home");
        assertThat(home.kind()).isEqualTo(AccountKind.PROPERTY);
        assertThat(home.name()).isEqualTo("Home");
        assertThat(home.valuationSource()).isEqualTo(ValuationSource.MANUAL);
        assertThat(home.linkedLoanKey()).isEqualTo("mortgage");
        assertThat(home.hidden()).isFalse();
        assertThat(balanceAt(home, TODAY))
                .isBetween(new BigDecimal("418000"), new BigDecimal("426000"));
        assertThat(balanceAt(home, DemoPersona.MORTGAGE_OPENED)).isEqualByComparingTo("405000.00");
    }

    @Test
    void carIsWorthEighteenThousandToday() {
        Account car = account("car");
        assertThat(car.kind()).isEqualTo(AccountKind.OTHER_ASSET);
        assertThat(car.name()).isEqualTo("Car");
        assertThat(car.linkedLoanKey()).isNull();
        assertThat(balanceAt(car, TODAY)).isEqualByComparingTo("18000.00");
        assertThat(balanceAt(car, DemoPersona.CAR_LOAN_OPENED))
                .isEqualByComparingTo(
                        DemoPersona.CAR_LOAN_PRINCIPAL.add(new BigDecimal("3000.00")));
    }

    @Test
    void assetsHaveADailyBalanceFromTheirStart() {
        for (String key : List.of("home", "car")) {
            Account a = account(key);
            LocalDate opened =
                    key.equals("home") ? DemoPersona.MORTGAGE_OPENED : DemoPersona.CAR_LOAN_OPENED;
            assertThat(a.balances().firstKey()).as(key).isEqualTo(opened);
            assertThat(a.balances().lastKey()).as(key).isEqualTo(TODAY);
            assertThat(a.balances())
                    .as(key)
                    .hasSize((int) ChronoUnit.DAYS.between(opened, TODAY) + 1);
            assertThat(a.balances().values()).allSatisfy(v -> assertThat(v.scale()).isEqualTo(2));
            assertThat(data.transactions()).noneMatch(t -> t.accountKey().equals(key));
        }
    }

    @Test
    void cashBalancesAreRunningSumsOfTransactions() {
        for (Account a : data.accounts()) {
            if (a.kind() != AccountKind.CASH && a.kind() != AccountKind.DEBT) {
                continue;
            }
            BigDecimal sum =
                    data.transactions().stream()
                            .filter(t -> t.accountKey().equals(a.key()))
                            .map(Transaction::amount)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
            // Debts are stored as positive balances owed, so money in lowers them.
            BigDecimal expected =
                    a.kind() == AccountKind.DEBT
                            ? a.openingBalance().subtract(sum)
                            : a.openingBalance().add(sum);
            assertThat(a.balances().lastEntry().getValue())
                    .as(a.key())
                    .isEqualByComparingTo(expected);
        }
    }

    @Test
    void everyCardPaymentHasAMatchingInflow() {
        List<Transaction> payments =
                data.transactions().stream()
                        .filter(t -> t.accountKey().equals("checking"))
                        .filter(t -> t.description().contains("AUTOPAY"))
                        .toList();
        assertThat(payments).hasSizeGreaterThan(200);
        for (Transaction out : payments) {
            assertThat(out.amount().signum()).isNegative();
            boolean matched =
                    data.transactions().stream()
                            .anyMatch(
                                    in ->
                                            account(in.accountKey()).kind() == AccountKind.DEBT
                                                    && in.amount().compareTo(out.amount().negate())
                                                            == 0
                                                    && Math.abs(
                                                                    ChronoUnit.DAYS.between(
                                                                            out.date(), in.date()))
                                                            <= 5
                                                    && in.description().contains("AUTOPAY"));
            assertThat(matched).as(out.sourceId()).isTrue();
        }
    }

    @Test
    void cardBStaysUnderEightPercent() {
        Account cardB = account("cardB");
        assertThat(cardB.apr()).isLessThan(new BigDecimal("8"));
        assertThat(balanceAt(cardB, TODAY)).isPositive();
        // Being paid down: less is owed now than a year ago.
        assertThat(balanceAt(cardB, TODAY)).isLessThan(balanceAt(cardB, TODAY.minusYears(1)));
        // No open debt that carries a balance is over 8%, so the person meets Silver. Card A is
        // paid in full every month, so it never counts as debt (design.md: a card is debt only
        // when it carries a balance).
        assertThat(data.accounts())
                .filteredOn(
                        a ->
                                a.kind() == AccountKind.DEBT
                                        && a.closedOn() == null
                                        && !a.paysInFull())
                .allSatisfy(a -> assertThat(a.apr()).isLessThan(new BigDecimal("8")))
                .isNotEmpty();
    }

    @Test
    void everyDebtHasATypeAndTheRankFactsAreMarked() {
        assertThat(data.accounts())
                .filteredOn(a -> a.kind() == AccountKind.DEBT)
                .extracting(Account::key, Account::debtType)
                .containsExactlyInAnyOrder(
                        tuple("cardA", DebtType.CARD),
                        tuple("cardB", DebtType.CARD),
                        tuple("oldCard", DebtType.CARD),
                        tuple("carLoan", DebtType.AUTO),
                        tuple("mortgage", DebtType.MORTGAGE));
        assertThat(data.accounts())
                .filteredOn(a -> a.kind() != AccountKind.DEBT)
                .allSatisfy(a -> assertThat(a.debtType()).as(a.key()).isNull());
        assertThat(data.accounts().stream().filter(Account::paysInFull).map(Account::key))
                .containsExactly("cardA");
        // Rainy Day Savings is the fund; the high-yield account is not.
        assertThat(data.accounts().stream().filter(Account::emergencyFund).map(Account::key))
                .containsExactly("savings");
        // The 401(k) is paid from the paycheck, so no transaction shows what goes in.
        assertThat(data.accounts().stream().filter(a -> a.monthlyContribution() != null))
                .singleElement()
                .satisfies(
                        a -> {
                            assertThat(a.key()).isEqualTo("k401");
                            assertThat(a.monthlyContribution()).isEqualByComparingTo("1250.00");
                        });
        assertThat(data.transactions()).noneMatch(t -> t.accountKey().equals("k401"));
    }

    /**
     * 3 × the average monthly spending over the latest twelve complete months before {@code date}
     * (fewer when the history is shorter): Gold's target.
     */
    private static BigDecimal goldTarget(LocalDate date) {
        List<BigDecimal> months = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            BigDecimal spent = spendingByMonth.get(YearMonth.from(date).minusMonths(i));
            if (spent != null) {
                months.add(spent);
            }
        }
        BigDecimal total = months.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.divide(BigDecimal.valueOf(months.size()), 10, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(3));
    }

    @Test
    void emergencyFundIsAboutEightyFivePercentOfGold() {
        BigDecimal share =
                balanceAt(account("savings"), TODAY)
                        .divide(goldTarget(TODAY), 4, RoundingMode.HALF_UP);

        assertThat(share).isBetween(new BigDecimal("0.75"), new BigDecimal("0.95"));
    }

    @Test
    void theFundStartsUnderBronzeAndPassesItBeforeTheOldCardIsCleared() {
        Account savings = account("savings");
        BigDecimal bronze = new BigDecimal("1000.00");
        assertThat(savings.balances().firstEntry().getValue()).isLessThan(bronze);
        LocalDate reached =
                savings.balances().entrySet().stream()
                        .filter(e -> e.getValue().compareTo(bronze) >= 0)
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        // Bronze takes 14 days in a row, and it must be held before Silver can be earned.
        assertThat(reached.plusDays(14)).isBefore(DemoPersona.BALANCE_TRANSFER);
        // It only ever grows, so Bronze is never lost.
        BigDecimal previous = BigDecimal.ZERO;
        for (BigDecimal balance : savings.balances().values()) {
            assertThat(balance).isGreaterThanOrEqualTo(previous);
            previous = balance;
        }

        // The old card is the only high-interest debt, and the balance transfer ends it.
        Account oldCard = account("oldCard");
        assertThat(oldCard.apr()).isGreaterThan(new BigDecimal("8"));
        assertThat(oldCard.balances().headMap(DemoPersona.BALANCE_TRANSFER).values())
                .allSatisfy(balance -> assertThat(balance).isPositive());
        assertThat(oldCard.balances().tailMap(DemoPersona.BALANCE_TRANSFER).values())
                .isNotEmpty()
                .allSatisfy(balance -> assertThat(balance).isEqualByComparingTo("0.00"));
    }

    @Test
    void theFundNeverReachesGold() {
        Account savings = account("savings");
        // The first three full months have to exist before there is a target.
        LocalDate first = savings.balances().firstKey().plusMonths(4).withDayOfMonth(1);
        for (var day : savings.balances().tailMap(first).entrySet()) {
            assertThat(day.getValue()).as("%s", day.getKey()).isLessThan(goldTarget(day.getKey()));
        }
    }

    @Test
    void aShorterHistoryOpensWithWhatTheEarlierTransfersPutIn() {
        Account oneYear =
                DemoPersona.generate(42, TODAY, 1).accounts().stream()
                        .filter(a -> a.key().equals("savings"))
                        .findFirst()
                        .orElseThrow();

        assertThat(balanceAt(oneYear, TODAY))
                .isEqualByComparingTo(balanceAt(account("savings"), TODAY));
        assertThat(oneYear.openingBalance()).isGreaterThan(new BigDecimal("1000.00"));
    }
}
