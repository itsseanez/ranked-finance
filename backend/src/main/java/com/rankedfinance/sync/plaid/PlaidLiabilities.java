package com.rankedfinance.sync.plaid;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class PlaidLiabilities {

    /** What we keep of a debt. Fields Plaid doesn't give for that debt type are null. */
    record DebtTerms(
            BigDecimal apr,
            BigDecimal minimumPayment,
            BigDecimal lastStatementBalance,
            BigDecimal lastPaymentAmount,
            BigDecimal lastStatementInterest) {}

    private PlaidLiabilities() {}

    /** Terms keyed by Plaid account id. A missing array and an empty one mean the same. */
    static Map<String, DebtTerms> terms(PlaidJson.LiabilitiesResponse response) {
        Map<String, DebtTerms> result = new HashMap<>();
        var l = response == null ? null : response.liabilities();
        if (l == null) {
            return result;
        }
        for (var c : orEmpty(l.credit())) {
            result.put(
                    c.accountId(),
                    new DebtTerms(
                            PlaidMoney.apr(aprFrom(c.aprs())),
                            PlaidMoney.cents(c.minimumPaymentAmount()),
                            PlaidMoney.cents(c.lastStatementBalance()),
                            PlaidMoney.cents(c.lastPaymentAmount()),
                            PlaidMoney.cents(interestSum(c.aprs()))));
        }
        for (var s : orEmpty(l.student())) {
            result.put(s.accountId(), simple(s.interestRatePercentage(), s.minimumPaymentAmount()));
        }
        for (var m : orEmpty(l.mortgage())) {
            result.put(m.accountId(), simple(rate(m.interestRate()), m.nextMonthlyPayment()));
        }
        for (var loan : orEmpty(l.loan())) {
            result.put(
                    loan.accountId(), simple(rate(loan.interestRate()), loan.nextPaymentAmount()));
        }
        for (var h : orEmpty(l.lineOfCredit())) {
            boolean hasAprs = h.aprs() != null && !h.aprs().isEmpty();
            BigDecimal apr = hasAprs ? aprFrom(h.aprs()) : rate(h.interestRate());
            result.put(h.accountId(), simple(apr, h.minimumPaymentAmount()));
        }
        return result;
    }

    private static DebtTerms simple(BigDecimal apr, BigDecimal minimumPayment) {
        return new DebtTerms(
                PlaidMoney.apr(apr), PlaidMoney.cents(minimumPayment), null, null, null);
    }

    private static BigDecimal rate(PlaidJson.InterestRate r) {
        return r == null ? null : r.percentage();
    }

    /**
     * The highest APR that applies to a balance (a 0% promo counts, so a card entirely on promo is
     * 0). With no balances reported, the purchase APR. Otherwise null.
     */
    private static BigDecimal aprFrom(List<PlaidJson.Apr> aprs) {
        var withBalance =
                orEmpty(aprs).stream()
                        .filter(a -> a.aprPercentage() != null)
                        .filter(
                                a ->
                                        a.balanceSubjectToApr() != null
                                                && a.balanceSubjectToApr().signum() > 0)
                        .map(PlaidJson.Apr::aprPercentage)
                        .max(Comparator.naturalOrder());
        if (withBalance.isPresent()) {
            return withBalance.get();
        }
        return orEmpty(aprs).stream()
                .filter(a -> "purchase_apr".equals(a.aprType()))
                .map(PlaidJson.Apr::aprPercentage)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private static BigDecimal interestSum(List<PlaidJson.Apr> aprs) {
        return orEmpty(aprs).stream()
                .map(PlaidJson.Apr::interestChargeAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal::add)
                .orElse(null);
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
