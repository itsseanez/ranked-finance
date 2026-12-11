package com.rankedfinance.ranks;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.ranks.RankFacts.Debt;
import com.rankedfinance.ranks.RankFacts.FactAccount;
import com.rankedfinance.ranks.RankFacts.HabitWindow;
import com.rankedfinance.ranks.RankResult.None;
import com.rankedfinance.ranks.RankResult.Parts;
import com.rankedfinance.ranks.RankResult.Progress;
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
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Turns one day's facts into the rank they qualify for and each rank's outcome and progress. A
 * stale input makes a rank {@link Outcome#UNVERIFIED} whatever its numbers say; otherwise a rank is
 * unverified only for the causes listed beside its method. Pure: facts and rules in, a result out.
 * No clock, no database, and every number comes from {@link RankRules}.
 *
 * <p>Comparisons use {@code compareTo}, never {@code equals}: for a BigDecimal, {@code equals} says
 * 1000.0 and 1000.00 differ.
 */
public final class RankEvaluator {

    static final String CHOOSE_EMERGENCY_FUND = "choose_emergency_fund";
    static final String ENTER_APR = "enter_apr";
    static final String NEEDS_SPENDING_HISTORY = "needs_spending_history";
    static final String NEEDS_INCOME = "needs_income";
    static final String RECONNECT_ACCOUNT = "reconnect_account";
    static final String CHOOSE_PRIMARY_RESIDENCE = "choose_primary_residence";
    static final String LINK_RENTAL_LOAN = "link_rental_loan";
    static final String NEEDS_INVESTING_HISTORY = "needs_investing_history";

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
        return new RankResult(qualifying, Collections.unmodifiableMap(statuses));
    }

    /**
     * Whether a debt that counts is known to be over the APR limit. That fails Silver outright; a
     * debt with no APR is not known to be high-interest, so on its own it leaves Silver unverified.
     */
    private static boolean hasKnownHighInterestDebt(RankFacts facts, RankRules rules) {
        return owed(facts).stream()
                .anyMatch(debt -> debt.apr() != null && debt.apr().compareTo(rules.maxApr()) > 0);
    }

    private static Status iron(RankFacts facts) {
        return new Status(
                facts.hasCountedAccount() ? Outcome.MET : Outcome.FAILED, new None(), null);
    }

    private static Status bronze(RankFacts facts, RankRules rules) {
        BigDecimal target = rules.emergencyFund();
        List<UUID> stale = stale(facts, FactAccount::isEmergencyFundCash);
        return decided(
                stale,
                false,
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
        // A debt with no APR can't be judged, unless another debt is known to be over the limit.
        boolean unverified = aprMissing && !hasKnownHighInterestDebt(facts, rules);
        return decided(
                stale(facts, account -> account.kind() == AccountKind.DEBT),
                unverified,
                inTheWay.isEmpty(),
                remaining(inTheWay),
                unverified ? ENTER_APR : null);
    }

    private static Status gold(RankFacts facts, RankRules rules) {
        Optional<BigDecimal> target = goldTarget(facts, rules);
        List<UUID> stale = stale(facts, FactAccount::isEmergencyFundCash);
        if (target.isEmpty()) {
            return decided(stale, true, false, new None(), NEEDS_SPENDING_HISTORY);
        }
        return decided(
                stale,
                false,
                facts.emergencyFund().compareTo(target.get()) >= 0,
                new Target(cents(facts.emergencyFund()), target.get()),
                null);
    }

    private static Status platinum(RankFacts facts, RankRules rules) {
        List<Debt> inTheWay = platinumDebt(facts, rules);
        Remaining debt = remaining(inTheWay);

        // Compared unrounded: 15% of 12,345.67 is 1,851.8505, so 1,851.85 is short. The target
        // shown rounds up, to the first whole cent that passes, and never goes below zero
        // (refunds of income can outweigh it).
        // With no window yet (not enough history) the rank is unverified; the figures shown read
        // as no income and nothing invested.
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

        Progress progress = new Parts(debt, invested);

        // Mortgages don't count here, so a stale mortgage doesn't either. The emergency fund and
        // the brokerage feed Platinum only as cover, so they count only when a low-rate debt
        // needs covering.
        Set<UUID> mortgages =
                facts.debts().stream()
                        .filter(d -> d.type() == DebtType.MORTGAGE)
                        .map(Debt::id)
                        .collect(Collectors.toSet());
        boolean coverNeeded = !lowRateDebt(facts, rules).isEmpty();
        List<UUID> stale =
                stale(
                        facts,
                        account ->
                                (account.kind() == AccountKind.DEBT
                                                && !mortgages.contains(account.id()))
                                        || (coverNeeded
                                                && (account.isEmergencyFundCash()
                                                        || account.kind()
                                                                == AccountKind.INVESTMENT)));
        if (!stale.isEmpty()) {
            return new Status(Outcome.UNVERIFIED, progress, RECONNECT_ACCOUNT, stale);
        }
        if (facts.investing().isEmpty()) {
            return new Status(Outcome.UNVERIFIED, progress, NEEDS_INVESTING_HISTORY, stale);
        }
        boolean met = inTheWay.isEmpty() && investedEnough;
        // When investing is met and the only thing in the way is debts with no rate, the rate
        // is what's missing, not the user's effort.
        boolean aprMissing =
                investedEnough
                        && !inTheWay.isEmpty()
                        && inTheWay.stream().allMatch(d -> d.apr() == null);
        if (aprMissing) {
            return new Status(Outcome.UNVERIFIED, progress, ENTER_APR, stale);
        }
        return new Status(
                met ? Outcome.MET : Outcome.FAILED,
                progress,
                hasIncome ? null : NEEDS_INCOME,
                stale);
    }

    /**
     * The non-mortgage debts in the way of Platinum: any at or over the covered rate or with no
     * rate, plus every low-rate one when together they aren't covered.
     */
    private static List<Debt> platinumDebt(RankFacts facts, RankRules rules) {
        List<Debt> inTheWay = new ArrayList<>();
        for (Debt debt : owed(facts)) {
            if (debt.type() != DebtType.MORTGAGE && !isLowRate(debt, rules)) {
                inTheWay.add(debt);
            }
        }
        List<Debt> lowRate = lowRateDebt(facts, rules);
        if (coverPool(facts, rules).compareTo(total(lowRate)) < 0) {
            inTheWay.addAll(lowRate);
        }
        return inTheWay;
    }

    /** The non-mortgage debts below the covered rate, which Platinum lets savings cover. */
    private static List<Debt> lowRateDebt(RankFacts facts, RankRules rules) {
        return owed(facts).stream()
                .filter(debt -> debt.type() != DebtType.MORTGAGE && isLowRate(debt, rules))
                .toList();
    }

    private static boolean isLowRate(Debt debt, RankRules rules) {
        return debt.apr() != null && debt.apr().compareTo(rules.coverBelowApr()) < 0;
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
        return decided(
                stale(facts, account -> true),
                false,
                facts.netWorth().compareTo(target) >= 0,
                new Target(cents(facts.netWorth()), cents(target)),
                null);
    }

    private static Status legend(RankFacts facts, RankRules rules) {
        Status status = legendStatus(facts, rules);
        if (facts.unchosenPropertyId() != null) {
            return status.withHint(CHOOSE_PRIMARY_RESIDENCE, facts.unchosenPropertyId());
        }
        if (facts.unlinkedRentalId() != null) {
            return status.withHint(LINK_RENTAL_LOAN, facts.unlinkedRentalId());
        }
        return status;
    }

    private static Status legendStatus(RankFacts facts, RankRules rules) {
        // Legend reads the liquid kinds, rentals, and rentals' linked loans.
        List<UUID> stale = stale(facts, FactAccount::countsTowardLegend);
        if (facts.monthlySpendingWithoutDebtPayments().isEmpty()) {
            return decided(stale, true, false, new None(), NEEDS_SPENDING_HISTORY);
        }
        BigDecimal yearsOfMonths =
                BigDecimal.valueOf((long) rules.spendingMultiple() * MONTHS_IN_A_YEAR);
        BigDecimal target =
                target(facts.monthlySpendingWithoutDebtPayments().get().multiply(yearsOfMonths));
        // Someone with no accounts and no spending has not reached independence.
        boolean somethingToCount = target.signum() > 0 || facts.hasCountedAccount();
        // The better of today and the average counts (when Legend isn't averaged, the facts carry
        // today's value as the average). The progress always shows today's number: Home keeps
        // showing live values.
        BigDecimal counted = facts.investedAssets().max(facts.investedAssetsAverage());
        return decided(
                stale,
                false,
                somethingToCount && counted.compareTo(target) >= 0,
                new Target(cents(facts.investedAssets()), target),
                null);
    }

    /** The ids of today's stale accounts that {@code affects} says this rank reads. */
    private static List<UUID> stale(RankFacts facts, Predicate<FactAccount> affects) {
        return facts.accounts().stream()
                .filter(FactAccount::stale)
                .filter(affects)
                .map(FactAccount::id)
                .toList();
    }

    /**
     * Builds a status. A stale input comes first (and is the reason shown); then {@code unverified}
     * for any other cause the rank can't be judged; then the numbers decide.
     */
    private static Status decided(
            List<UUID> stale,
            boolean unverified,
            boolean met,
            Progress progress,
            String lockedReason) {
        if (!stale.isEmpty()) {
            return new Status(Outcome.UNVERIFIED, progress, RECONNECT_ACCOUNT, stale);
        }
        Outcome outcome = unverified ? Outcome.UNVERIFIED : met ? Outcome.MET : Outcome.FAILED;
        return new Status(outcome, progress, lockedReason, stale);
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
