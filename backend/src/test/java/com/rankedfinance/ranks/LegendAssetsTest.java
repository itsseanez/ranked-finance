package com.rankedfinance.ranks;

import static com.rankedfinance.accounts.AccountBuilder.account;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LegendAssetsTest {

    private final Map<UUID, BigDecimal> balances = new HashMap<>();

    /** An account of {@code kind} holding {@code balance} on the day. */
    private Account holding(AccountKind kind, String balance) {
        return withBalance(account().kind(kind).build(), balance);
    }

    private Account withBalance(Account account, String balance) {
        balances.put(account.id(), new BigDecimal(balance));
        return account;
    }

    private Account mortgage(String balance) {
        return withBalance(account().debt(DebtType.MORTGAGE).build(), balance);
    }

    private Account residence(String value, Account loan) {
        return withBalance(
                account()
                        .kind(AccountKind.PROPERTY)
                        .primaryResidence(true)
                        .linkedLoan(loan == null ? null : loan.id())
                        .build(),
                value);
    }

    private Account rental(String value, Account loan) {
        return withBalance(
                account()
                        .kind(AccountKind.PROPERTY)
                        .linkedLoan(loan == null ? null : loan.id())
                        .build(),
                value);
    }

    /** The day's total with a residence flagged on one of the user's accounts. */
    private BigDecimal total(Account... counted) {
        return LegendAssets.total(true, List.of(counted), balances);
    }

    @Test
    void countsLiquidKinds() {
        assertThat(
                        total(
                                holding(AccountKind.CASH, "1000.00"),
                                holding(AccountKind.INVESTMENT, "2000.00"),
                                holding(AccountKind.RETIREMENT, "3000.00"),
                                holding(AccountKind.HSA, "400.00"),
                                holding(AccountKind.CRYPTO, "50.00")))
                .isEqualByComparingTo("6450.00");
    }

    @Test
    void noResidenceFlaggedLeavesPropertyOut() {
        Account cash = holding(AccountKind.CASH, "1000.00");
        Account property = holding(AccountKind.PROPERTY, "300000.00");

        assertThat(LegendAssets.residenceFlagged(List.of(cash, property))).isFalse();
        assertThat(LegendAssets.total(false, List.of(cash, property), balances))
                .isEqualByComparingTo("1000.00");
        assertThat(LegendAssets.counting(false, List.of(cash, property)))
                .containsExactly(cash.id());
    }

    @Test
    void rentalEquityCounts() {
        Account home = residence("500000.00", null);
        Account loan = mortgage("300000.00");
        Account rental = rental("400000.00", loan);
        Account cash = holding(AccountKind.CASH, "1000.00");

        assertThat(total(home, rental, loan, cash)).isEqualByComparingTo("101000.00");
        assertThat(LegendAssets.counting(true, List.of(home, rental, loan, cash)))
                .containsExactlyInAnyOrder(rental.id(), loan.id(), cash.id());
    }

    @Test
    void residenceAndItsLoanAreLeftOut() {
        Account loan = mortgage("450000.00");
        Account home = residence("500000.00", loan);
        Account cash = holding(AccountKind.CASH, "1000.00");

        assertThat(total(home, loan, cash)).isEqualByComparingTo("1000.00");
        assertThat(LegendAssets.counting(true, List.of(home, loan, cash)))
                .containsExactly(cash.id());
    }

    @Test
    void underwaterRentalLowersTotal() {
        Account home = residence("500000.00", null);
        Account loan = mortgage("250000.00");
        Account rental = rental("200000.00", loan);
        Account cash = holding(AccountKind.CASH, "100000.00");

        assertThat(total(home, rental, loan, cash)).isEqualByComparingTo("50000.00");
    }

    @Test
    void rentalWithLoanMissingThatDayCountsFullValue() {
        Account home = residence("500000.00", null);
        Account loan = account().debt(DebtType.MORTGAGE).build(); // no balance that day
        Account rental = rental("400000.00", loan);

        assertThat(total(home, rental, loan)).isEqualByComparingTo("400000.00");
        // A loan that isn't counted that day (closed, say) isn't in the list at all.
        assertThat(total(home, rental)).isEqualByComparingTo("400000.00");
    }

    @Test
    void otherAssetsAndDebtsLeftOut() {
        Account car = holding(AccountKind.OTHER_ASSET, "40000.00");
        Account auto = withBalance(account().debt(DebtType.AUTO).build(), "10000.00");
        Account cash = holding(AccountKind.CASH, "1000.00");

        assertThat(total(car, auto, cash)).isEqualByComparingTo("1000.00");
        assertThat(LegendAssets.counting(true, List.of(car, auto, cash)))
                .containsExactly(cash.id());
    }

    @Test
    void rentalLoanUnlinkedWhenMortgageAndBareRental() {
        Account loan = mortgage("300000.00");
        Account home = residence("500000.00", null);
        Account bareRental = rental("400000.00", null);
        assertThat(LegendAssets.rentalLoanUnlinked(true, List.of(home, bareRental, loan))).isTrue();

        Account homeWithLoan = residence("500000.00", loan);
        assertThat(LegendAssets.rentalLoanUnlinked(true, List.of(homeWithLoan, bareRental, loan)))
                .isFalse();

        Account unflagged = holding(AccountKind.PROPERTY, "500000.00");
        assertThat(LegendAssets.rentalLoanUnlinked(false, List.of(unflagged, bareRental, loan)))
                .isFalse();
    }

    @Test
    void residenceFlaggedReadsEveryAccountNotJustTheDaysCountedOnes() {
        Account home = residence("500000.00", null);
        Account rental = rental("400000.00", null);
        Account cash = holding(AccountKind.CASH, "1000.00");

        assertThat(LegendAssets.residenceFlagged(List.of(home, rental, cash))).isTrue();
    }

    @Test
    void flaggedResidenceMissingFromTheDayStillLetsARentalCount() {
        // The residence is sold, in another currency, or has no row yet that day: it isn't in
        // the day's counted list, but a residence is still flagged on the user's accounts.
        Account loan = mortgage("300000.00");
        Account rental = rental("400000.00", loan);
        Account cash = holding(AccountKind.CASH, "1000.00");
        List<Account> counted = List.of(rental, loan, cash);

        assertThat(LegendAssets.total(true, counted, balances)).isEqualByComparingTo("101000.00");
        assertThat(LegendAssets.counting(true, counted))
                .containsExactlyInAnyOrder(rental.id(), loan.id(), cash.id());

        Account bareRental = rental("200000.00", null);
        assertThat(LegendAssets.rentalLoanUnlinked(true, List.of(bareRental, mortgage("1.00"))))
                .isTrue();
    }

    @Test
    void theFlaggedResidenceNeverCountsAsARental() {
        Account home = residence("500000.00", null);
        Account cash = holding(AccountKind.CASH, "1000.00");

        assertThat(total(home, cash)).isEqualByComparingTo("1000.00");
        assertThat(LegendAssets.counting(true, List.of(home, cash))).containsExactly(cash.id());
    }
}
