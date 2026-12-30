package com.rankedfinance.peers;

import static com.rankedfinance.accounts.AccountBuilder.account;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The household's debts today by SCF row (spec, Debt vs peers). */
class PeerDebtsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);

    private static Map<String, BigDecimal> debts(Account... accounts) {
        return PeerDebts.household(List.of(accounts), "USD", TODAY);
    }

    private static BigDecimal money(String v) {
        return new BigDecimal(v);
    }

    @Test
    void everyRowIsPresentWithNoDebt() {
        assertThat(debts(account().balance("5000.00").build()))
                .containsOnlyKeys("card", "auto", "student", "mortgage", "other")
                .allSatisfy((k, v) -> assertThat(v).isEqualByComparingTo("0"));
    }

    @Test
    void paidInFullCardCountsAsZero() {
        Map<String, BigDecimal> debts =
                debts(account().debt(DebtType.CARD).balance("1200.00").paysInFull().build());

        assertThat(debts.get("card")).isEqualByComparingTo("0");
    }

    @Test
    void cardCarryingBalanceCounts() {
        Map<String, BigDecimal> debts =
                debts(
                        account()
                                .debt(DebtType.CARD)
                                .balance("1500.00")
                                .statement("2000.00", "500.00", "30.00")
                                .build(),
                        // Paid the whole last statement, no interest: a bill, not debt.
                        account()
                                .debt(DebtType.CARD)
                                .balance("800.00")
                                .statement("700.00", "700.00", "0.00")
                                .build());

        assertThat(debts.get("card")).isEqualTo(money("1500.00"));
    }

    @Test
    void typesMapToRows() {
        Map<String, BigDecimal> debts =
                debts(
                        account().debt(DebtType.AUTO).balance("12000.00").build(),
                        account().debt(DebtType.STUDENT).balance("30000.00").build(),
                        account().debt(DebtType.OTHER).balance("2500.00").build(),
                        account().debt(DebtType.MORTGAGE).balance("250000.00").build());

        assertThat(debts.get("auto")).isEqualTo(money("12000.00"));
        assertThat(debts.get("student")).isEqualTo(money("30000.00"));
        assertThat(debts.get("other")).isEqualTo(money("2500.00"));
        assertThat(debts.get("mortgage")).isEqualTo(money("250000.00"));
    }

    @Test
    void helocIsMortgage() {
        // DebtType files a provider's "home equity" loan under MORTGAGE.
        assertThat(DebtType.fromProvider("loan", "home equity")).isEqualTo(DebtType.MORTGAGE);
        Account mortgage = account().debt(DebtType.MORTGAGE).balance("200000.00").build();
        Account heloc =
                account()
                        .debt(DebtType.fromProvider("loan", "home equity"))
                        .balance("40000.00")
                        .build();
        Account home =
                account()
                        .kind(AccountKind.PROPERTY)
                        .balance("500000.00")
                        .primaryResidence(true)
                        .linkedLoan(mortgage.id())
                        .build();

        Map<String, BigDecimal> debts = debts(mortgage, heloc, home);

        assertThat(debts.get("mortgage")).isEqualTo(money("240000.00"));
        assertThat(debts.get("other")).isEqualByComparingTo("0");
    }

    @Test
    void rentalLoanIsOther() {
        Account homeLoan = account().debt(DebtType.MORTGAGE).balance("200000.00").build();
        Account rentalLoan = account().debt(DebtType.MORTGAGE).balance("150000.00").build();
        Account home =
                account()
                        .kind(AccountKind.PROPERTY)
                        .balance("400000.00")
                        .primaryResidence(true)
                        .linkedLoan(homeLoan.id())
                        .build();
        Account rental =
                account()
                        .kind(AccountKind.PROPERTY)
                        .balance("300000.00")
                        .primaryResidence(false)
                        .linkedLoan(rentalLoan.id())
                        .build();

        Map<String, BigDecimal> debts = debts(homeLoan, rentalLoan, home, rental);

        assertThat(debts.get("mortgage")).isEqualTo(money("200000.00"));
        assertThat(debts.get("other")).isEqualTo(money("150000.00"));
    }

    @Test
    void privateAndClosedAccountsIgnored() {
        Map<String, BigDecimal> debts =
                debts(
                        account().debt(DebtType.AUTO).balance("9000.00").privateAccount().build(),
                        account()
                                .debt(DebtType.AUTO)
                                .balance("4000.00")
                                .closedOn(TODAY.minusDays(1))
                                .build(),
                        account().debt(DebtType.STUDENT).balance("7000.00").currency("CAD").build(),
                        account().debt(DebtType.OTHER).noSnapshot().build(),
                        account().debt(DebtType.AUTO).balance("3000.00").build());

        assertThat(debts.get("auto")).isEqualTo(money("3000.00"));
        assertThat(debts.get("student")).isEqualByComparingTo("0");
        assertThat(debts.get("other")).isEqualByComparingTo("0");
    }
}
