package com.rankedfinance.ranks;

import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.ranks.RankFacts.Debt;
import com.rankedfinance.ranks.RankFacts.HabitWindow;
import com.rankedfinance.ranks.RankResult.None;
import com.rankedfinance.ranks.RankResult.Parts;
import com.rankedfinance.ranks.RankResult.Remaining;
import com.rankedfinance.ranks.RankResult.Status;
import com.rankedfinance.ranks.RankResult.Target;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Turns one day's facts into the rank they qualify for and each rank's progress. Pure: facts and
 * rules in, a result out. No clock, no database, and every number comes from {@link RankRules}.
 *
 * <p>Comparisons use {@code compareTo}, never {@code equals}: for a BigDecimal, {@code equals} says
 * 1000.0 and 1000.00 differ.
 */
public final class RankEvaluator {

    static final String CHOOSE_EMERGENCY_FUND = "choose_emergency_fund";
    static final String ENTER_APR = "enter_apr";
    static final String NEEDS_SPENDING_HISTORY = "needs_spending_history";
    static final String NEEDS_INCOME = "needs_income";

    private static final int MONTHS_IN_A_YEAR = 12;

    private RankEvaluator() {}

    public static RankResult evaluate(RankFacts facts, RankRules rules) {
        // An EnumMap is a Map keyed by an enum, kept in the enum's order (lowest rank first).
        Map<Rank, Status> statuses = new EnumMap<>(Rank.class);
        statuses.put(Rank.IRON, iron(facts));
        statuses.put(Rank.BRONZE, bronze(facts, rules));
        statuses.put(Rank.SILVER, silver(facts, rules));
        statuses.put(Rank.GOLD, gold(facts, rules));
        statuses.put(Rank.PLATINUM, platinum(facts, rules));
        statuses.put(Rank.DIAMOND, netWorth(Rank.DIAMOND, facts, rules));
        statuses.put(Rank.MASTER, netWorth(Rank.MASTER, facts, rules));
        statuses.put(Rank.GRANDMASTER, netWorth(Rank.GRANDMASTER, facts, rules));
        statuses.put(Rank.LEGEND, legend(facts, rules));

        // Ranks stack: climb from the bottom and stop at the first rank that isn't met.
        Optional<Rank> qualifying = Optional.empty();
        for (Rank rank : Rank.values()) {
            if (!statuses.get(rank).met()) {
                break;
            }
            qualifying = Optional.of(rank);
        }
        Optional<Rank> fastDropRank =
                hasKnownHighInterestDebt(facts, rules)
                        ? Optional.of(Rank.SILVER)
                        : Optional.empty();
        return new RankResult(qualifying, fastDropRank, Collections.unmodifiableMap(statuses));
    }

    /**
     * Whether a debt that counts is known to be over the APR limit. Only this costs Silver on its
     * fast count; a debt with no APR is not known to be high-interest.
     */
    private static boolean hasKnownHighInterestDebt(RankFacts facts, RankRules rules) {
        return owed(facts).stream()
                .anyMatch(debt -> debt.apr() != null && debt.apr().compareTo(rules.maxApr()) > 0);
    }

    private static Status iron(RankFacts facts) {
        return new Status(facts.hasCountedAccount(), new None(), null);
    }

    private static Status bronze(RankFacts facts, RankRules rules) {
        BigDecimal target = rules.emergencyFund();
        return new Status(
                facts.emergencyFund().compareTo(target) >= 0,
                new Target(cents(facts.emergencyFund()), cents(target)),
                facts.hasEmergencyFundAccount() ? null : CHOOSE_EMERGENCY_FUND);
    }

    private static Status silver(RankFacts facts, RankRules rules) {
        List<Debt> inTheWay = new ArrayList<>();
        boolean aprMissing = false;
        for (Debt debt : owed(facts)) {
            if (debt.apr() == null) {
                aprMissing = true;
                inTheWay.add(debt);
            } else if (debt.apr().compareTo(rules.maxApr()) > 0) {
                inTheWay.add(debt);
            }
        }
        return new Status(inTheWay.isEmpty(), remaining(inTheWay), aprMissing ? ENTER_APR : null);
    }

    private static Status gold(RankFacts facts, RankRules rules) {
        Optional<BigDecimal> target = goldTarget(facts, rules);
        if (target.isEmpty()) {
            return new Status(false, new None(), NEEDS_SPENDING_HISTORY);
        }
        return new Status(
                facts.emergencyFund().compareTo(target.get()) >= 0,
                new Target(cents(facts.emergencyFund()), target.get()),
                null);
    }

    private static Status platinum(RankFacts facts, RankRules rules) {
        Remaining debt = platinumDebt(facts, rules);

        // Compared unrounded: 15% of 12,345.67 is 1,851.8505, so 1,851.85 is short. The target
        // shown rounds up, to the first whole cent that passes, and never goes below zero
        // (refunds of income can outweigh it).
        // With no window yet (not enough history), it reads as no income and nothing invested.
        BigDecimal income = facts.investing().map(HabitWindow::income).orElse(BigDecimal.ZERO);
        BigDecimal investedTotal =
                facts.investing().map(HabitWindow::invested).orElse(BigDecimal.ZERO);
        BigDecimal needed = rules.investedShare().multiply(income);
        boolean hasIncome = income.signum() > 0;
        boolean investedEnough = hasIncome && investedTotal.compareTo(needed) >= 0;
        Target invested =
                new Target(
                        cents(investedTotal),
                        needed.max(BigDecimal.ZERO).setScale(2, RoundingMode.CEILING));

        return new Status(
                debt.count() == 0 && investedEnough,
                new Parts(debt, invested),
                hasIncome ? null : NEEDS_INCOME);
    }

    /**
     * The non-mortgage debts in the way of Platinum: any at or over the covered rate or with no
     * rate, plus every low-rate one when together they aren't covered.
     */
    private static Remaining platinumDebt(RankFacts facts, RankRules rules) {
        List<Debt> inTheWay = new ArrayList<>();
        List<Debt> lowRate = new ArrayList<>();
        for (Debt debt : owed(facts)) {
            if (debt.type() == DebtType.MORTGAGE) {
                continue;
            }
            if (debt.apr() != null && debt.apr().compareTo(rules.coverBelowApr()) < 0) {
                lowRate.add(debt);
            } else {
                inTheWay.add(debt);
            }
        }
        if (coverPool(facts, rules).compareTo(total(lowRate)) < 0) {
            inTheWay.addAll(lowRate);
        }
        return remaining(inTheWay);
    }

    /**
     * What could pay off low-rate debt today: the emergency fund beyond Gold's target, plus the
     * brokerage. With no spending history there is no "beyond Gold" yet, so only the brokerage.
     */
    private static BigDecimal coverPool(RankFacts facts, RankRules rules) {
        BigDecimal beyondGold =
                goldTarget(facts, rules)
                        .map(target -> facts.emergencyFund().subtract(target).max(BigDecimal.ZERO))
                        .orElse(BigDecimal.ZERO);
        return beyondGold.add(facts.brokerage());
    }

    private static Status netWorth(Rank rank, RankFacts facts, RankRules rules) {
        BigDecimal target = rules.netWorth(rank);
        return new Status(
                facts.netWorth().compareTo(target) >= 0,
                new Target(cents(facts.netWorth()), cents(target)),
                null);
    }

    private static Status legend(RankFacts facts, RankRules rules) {
        if (facts.monthlySpendingWithoutDebtPayments().isEmpty()) {
            return new Status(false, new None(), NEEDS_SPENDING_HISTORY);
        }
        BigDecimal yearsOfMonths =
                BigDecimal.valueOf((long) rules.spendingMultiple() * MONTHS_IN_A_YEAR);
        BigDecimal target =
                target(facts.monthlySpendingWithoutDebtPayments().get().multiply(yearsOfMonths));
        // Someone with no accounts and no spending has not reached independence.
        boolean somethingToCount = target.signum() > 0 || facts.hasCountedAccount();
        return new Status(
                somethingToCount && facts.investedAssets().compareTo(target) >= 0,
                new Target(cents(facts.investedAssets()), target),
                null);
    }

    /** Gold's emergency fund target; empty while monthly spending is unknown. */
    private static Optional<BigDecimal> goldTarget(RankFacts facts, RankRules rules) {
        return facts.monthlySpending()
                .map(
                        spending ->
                                target(
                                        spending.multiply(
                                                BigDecimal.valueOf(rules.spendingMonths()))));
    }

    /** Debts that count: {@code CardDebt} said it is debt, and there is a balance. */
    private static List<Debt> owed(RankFacts facts) {
        return facts.debts().stream()
                .filter(debt -> debt.isDebt() && debt.balance().signum() > 0)
                .toList();
    }

    private static Remaining remaining(List<Debt> debts) {
        return new Remaining(debts.size(), cents(total(debts)));
    }

    private static BigDecimal total(List<Debt> debts) {
        // reduce works like Array.prototype.reduce: start at zero and add each balance.
        return debts.stream().map(Debt::balance).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** A target built from spending: to the cent, and never below zero (refunds can outweigh). */
    private static BigDecimal target(BigDecimal amount) {
        return cents(amount.max(BigDecimal.ZERO));
    }

    private static BigDecimal cents(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}
