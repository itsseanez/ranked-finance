package com.rankedfinance.sync.plaid;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PlaidLiabilitiesTest {

    private static BigDecimal d(String s) {
        return s == null ? null : new BigDecimal(s);
    }

    private static PlaidJson.Apr apr(String type, String pct, String balance, String interest) {
        return new PlaidJson.Apr(type, d(pct), d(balance), d(interest));
    }

    private static PlaidJson.CreditLiability card(List<PlaidJson.Apr> aprs) {
        return new PlaidJson.CreditLiability("card1", aprs, d("35.00"), d("512.349"), d("100"));
    }

    private static PlaidJson.LiabilitiesResponse credit(PlaidJson.CreditLiability c) {
        return new PlaidJson.LiabilitiesResponse(
                new PlaidJson.Liabilities(List.of(c), null, null, null, null));
    }

    @Test
    void highestAprWithABalanceWins() {
        var terms =
                PlaidLiabilities.terms(
                                credit(
                                        card(
                                                List.of(
                                                        apr("purchase_apr", "24", "200", null),
                                                        apr("special", "0", "5000", null)))))
                        .get("card1");
        assertThat(terms.apr()).isEqualTo(new BigDecimal("24.000"));
    }

    @Test
    void cardEntirelyOnPromoIsZero() {
        var terms =
                PlaidLiabilities.terms(
                                credit(
                                        card(
                                                List.of(
                                                        apr("purchase_apr", "24", "0", null),
                                                        apr("special", "0", "5000", null)))))
                        .get("card1");
        assertThat(terms.apr()).isEqualByComparingTo("0");
    }

    @Test
    void noBalancesFallBackToPurchaseApr() {
        var terms =
                PlaidLiabilities.terms(
                                credit(
                                        card(
                                                List.of(
                                                        apr("cash_apr", "29.9", null, null),
                                                        apr("purchase_apr", "21.5", null, null)))))
                        .get("card1");
        assertThat(terms.apr()).isEqualTo(new BigDecimal("21.500"));
    }

    @Test
    void noAprsIsNull() {
        assertThat(PlaidLiabilities.terms(credit(card(List.of()))).get("card1").apr()).isNull();
        assertThat(PlaidLiabilities.terms(credit(card(null))).get("card1").apr()).isNull();
    }

    @Test
    void statementInterestIsTheSumOfCharges() {
        var terms =
                PlaidLiabilities.terms(
                                credit(
                                        card(
                                                List.of(
                                                        apr("purchase_apr", "24", "200", "3.10"),
                                                        apr("cash_apr", "29", null, null),
                                                        apr("special", "0", "10", "1.234")))))
                        .get("card1");
        assertThat(terms.lastStatementInterest()).isEqualTo(new BigDecimal("4.33"));
        assertThat(terms.lastStatementBalance()).isEqualTo(new BigDecimal("512.35"));
        assertThat(terms.lastPaymentAmount()).isEqualTo(new BigDecimal("100.00"));
        assertThat(terms.minimumPayment()).isEqualTo(new BigDecimal("35.00"));

        var none =
                PlaidLiabilities.terms(
                                credit(card(List.of(apr("purchase_apr", "24", "200", null)))))
                        .get("card1");
        assertThat(none.lastStatementInterest()).isNull();
    }

    @Test
    void missingArraysMeanNoTerms() {
        assertThat(PlaidLiabilities.terms(new PlaidJson.LiabilitiesResponse(null))).isEmpty();
        assertThat(
                        PlaidLiabilities.terms(
                                new PlaidJson.LiabilitiesResponse(
                                        new PlaidJson.Liabilities(null, null, null, null, null))))
                .isEmpty();
        assertThat(
                        PlaidLiabilities.terms(
                                new PlaidJson.LiabilitiesResponse(
                                        new PlaidJson.Liabilities(
                                                List.of(), List.of(), List.of(), List.of(),
                                                List.of()))))
                .isEmpty();
    }

    @Test
    void studentLoanUsesItsInterestRate() {
        var student = new PlaidJson.StudentLiability("s1", d("5.5"), d("120"));
        Map<String, PlaidLiabilities.DebtTerms> terms =
                PlaidLiabilities.terms(
                        new PlaidJson.LiabilitiesResponse(
                                new PlaidJson.Liabilities(
                                        null, List.of(student), null, null, null)));
        assertThat(terms.get("s1").apr()).isEqualTo(new BigDecimal("5.500"));
        assertThat(terms.get("s1").minimumPayment()).isEqualTo(new BigDecimal("120.00"));
        assertThat(terms.get("s1").lastStatementBalance()).isNull();
    }

    @Test
    void mortgageMinimumIsNextMonthlyPayment() {
        var mortgage =
                new PlaidJson.MortgageLiability(
                        "m1", new PlaidJson.InterestRate(d("3.25"), "fixed"), d("1800.126"));
        var terms =
                PlaidLiabilities.terms(
                                new PlaidJson.LiabilitiesResponse(
                                        new PlaidJson.Liabilities(
                                                null, null, List.of(mortgage), null, null)))
                        .get("m1");
        assertThat(terms.apr()).isEqualTo(new BigDecimal("3.250"));
        assertThat(terms.minimumPayment()).isEqualTo(new BigDecimal("1800.13"));
    }

    @Test
    void autoLoanUsesNextPaymentAmount() {
        var loan =
                new PlaidJson.LoanLiability(
                        "l1", new PlaidJson.InterestRate(d("6.9"), "fixed"), d("410"));
        var terms =
                PlaidLiabilities.terms(
                                new PlaidJson.LiabilitiesResponse(
                                        new PlaidJson.Liabilities(
                                                null, null, null, List.of(loan), null)))
                        .get("l1");
        assertThat(terms.apr()).isEqualTo(new BigDecimal("6.900"));
        assertThat(terms.minimumPayment()).isEqualTo(new BigDecimal("410.00"));
    }

    @Test
    void helocWithoutAprsUsesItsInterestRate() {
        var heloc =
                new PlaidJson.LineOfCreditLiability(
                        "h1", null, new PlaidJson.InterestRate(d("8.25"), "variable"), d("75"));
        var terms =
                PlaidLiabilities.terms(
                                new PlaidJson.LiabilitiesResponse(
                                        new PlaidJson.Liabilities(
                                                null, null, null, null, List.of(heloc))))
                        .get("h1");
        assertThat(terms.apr()).isEqualTo(new BigDecimal("8.250"));
        assertThat(terms.minimumPayment()).isEqualTo(new BigDecimal("75.00"));
    }

    @Test
    void helocWithAprsUsesTheCardRule() {
        var heloc =
                new PlaidJson.LineOfCreditLiability(
                        "h1",
                        List.of(apr("purchase_apr", "9", "1000", null)),
                        new PlaidJson.InterestRate(d("8.25"), "variable"),
                        null);
        var terms =
                PlaidLiabilities.terms(
                                new PlaidJson.LiabilitiesResponse(
                                        new PlaidJson.Liabilities(
                                                null, null, null, null, List.of(heloc))))
                        .get("h1");
        assertThat(terms.apr()).isEqualTo(new BigDecimal("9.000"));
        assertThat(terms.minimumPayment()).isNull();
    }
}
