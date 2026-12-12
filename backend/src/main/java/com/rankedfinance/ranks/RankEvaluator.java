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
    public static final String NEEDS_SPENDING_HISTORY = "needs_spending_history";
    public static final String NEEDS_INCOME = "needs_income";
    static final String RECONNECT_ACCOUNT = "reconnect_account";
    static final String CHOOSE_PRIMARY_RESIDENCE = "choose_primary_residence";
    static final String LINK_RENTAL_LOAN = "link_rental_loan";
    public static final String NEEDS_INVESTING_HISTORY = "needs_investing_history";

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
        for (Rank rank : RankRules.SCALED_TO_SPENDING) {
            statuses.put(rank, livable(rank, facts, rules));
        }
        addResidenceHint(statuses, facts);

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
        return owed(facts.debts()).stream()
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
        List<Debt> inTheWay = silverDebt(facts.debts(), rules);
        boolean aprMissing = inTheWay.stream().anyMatch(debt -> debt.apr() == null);
        // A debt with no APR can't be judged, unless another debt is known to be over the limit.
        boolean unverified = aprMissing && !hasKnownHighInterestDebt(facts, rules);
        return decided(
                stale(facts, account -> account.kind() == AccountKind.DEBT),
                unverified,
                inTheWay.isEmpty(),
                remaining(inTheWay),
                unverified ? ENTER_APR : null);
    }

    /**
     * The debts in the way of Silver: those that count and are over the APR limit, or have no APR.
     * Shared with {@link RankPaceService}, which measures how fast they fall, and the plan, which
     * makes one step per debt.
     */
    public static List<Debt> silverDebt(List<Debt> debts, RankRules rules) {
        return owed(debts).stream()
                .filter(debt -> debt.apr() == null || debt.apr().compareTo(rules.maxApr()) > 0)
                .toList();
    }

    private static Status gold(RankFacts facts, RankRules rules) {
        Optional<BigDecimal> target = goldTarget(facts.monthlySpending(), rules);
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
        List<Debt> inTheWay =
                platinumDebt(facts.debts(), facts.emergencyFund(), facts.monthlySpending(), rules);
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
        boolean investedEnough = investedEnough(income, investedTotal, rules);
        Target invested =
                new Target(
                        cents(investedTotal),
                        needed.max(BigDecimal.ZERO).setScale(2, RoundingMode.CEILING));

        Progress progress = new Parts(debt, invested);

        // Mortgages don't count here, so a stale mortgage doesn't either. The emergency fund
        // feeds Platinum only as cover, so it counts only when a low-rate debt needs covering.
        // The brokerage never feeds Platinum, so a stale one doesn't matter here.
        Set<UUID> mortgages =
                facts.debts().stream()
                        .filter(d -> d.type() == DebtType.MORTGAGE)
                        .map(Debt::id)
                        .collect(Collectors.toSet());
        boolean coverNeeded = !lowRateDebt(facts.debts(), rules).isEmpty();
        List<UUID> stale =
                stale(
                        facts,
                        account ->
                                (account.kind() == AccountKind.DEBT
                                                && !mortgages.contains(account.id()))
                                        || (coverNeeded && account.isEmergencyFundCash()));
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
     * Platinum's investing part on one window: there was income, and at least the invested share of
     * it was invested. Compared unrounded.
     */
    public static boolean investedEnough(BigDecimal income, BigDecimal invested, RankRules rules) {
        return income.signum() > 0
                && invested.compareTo(rules.investedShare().multiply(income)) >= 0;
    }

    /**
     * The non-mortgage debts in the way of Platinum: any at or over the covered rate or with no
     * rate, plus every low-rate one when together they aren't covered by the emergency fund beyond
     * Gold's target. Takes the parts of the facts it reads, so {@link RankPaceService} can ask the
     * same question of a past month-end.
     */
    public static List<Debt> platinumDebt(
            List<Debt> debts,
            BigDecimal emergencyFund,
            Optional<BigDecimal> monthlySpending,
            RankRules rules) {
        List<Debt> inTheWay = new ArrayList<>();
        for (Debt debt : owed(debts)) {
            if (debt.type() != DebtType.MORTGAGE && !isLowRate(debt, rules)) {
                inTheWay.add(debt);
            }
        }
        List<Debt> lowRate = lowRateDebt(debts, rules);
        if (coverPool(emergencyFund, monthlySpending, rules).compareTo(total(lowRate)) < 0) {
            inTheWay.addAll(lowRate);
        }
        return inTheWay;
    }

    /** The non-mortgage debts below the covered rate, which Platinum lets savings cover. */
    private static List<Debt> lowRateDebt(List<Debt> debts, RankRules rules) {
        return owed(debts).stream()
                .filter(debt -> debt.type() != DebtType.MORTGAGE && isLowRate(debt, rules))
                .toList();
    }

    private static boolean isLowRate(Debt debt, RankRules rules) {
        return debt.apr() != null && debt.apr().compareTo(rules.coverBelowApr()) < 0;
    }

    /**
     * What could pay off low-rate debt today: the emergency fund beyond Gold's target. With no
     * spending history there is no "beyond Gold" yet, so nothing.
     */
    private static BigDecimal coverPool(
            BigDecimal emergencyFund, Optional<BigDecimal> monthlySpending, RankRules rules) {
        return goldTarget(monthlySpending, rules)
                .map(target -> emergencyFund.subtract(target).max(BigDecimal.ZERO))
                .orElse(BigDecimal.ZERO);
    }

    /**
     * Diamond to Legend: invested assets (what {@link LegendAssets} counts) against the rank's
     * multiple of yearly spending without debt payments. Unverified while that spending is unknown.
     */
    private static Status livable(Rank rank, RankFacts facts, RankRules rules) {
        // These ranks read the liquid kinds, rentals, and rentals' linked loans.
        List<UUID> stale = stale(facts, FactAccount::countsTowardLegend);
        Optional<BigDecimal> livableTarget =
                livableTarget(rank, facts.monthlySpendingWithoutDebtPayments(), rules);
        if (livableTarget.isEmpty()) {
            return decided(stale, true, false, new None(), NEEDS_SPENDING_HISTORY);
        }
        BigDecimal target = livableTarget.get();
        // Someone with no accounts and no spending has not reached any of these.
        boolean somethingToCount = target.signum() > 0 || facts.hasCountedAccount();
        // On a rolling average the better of today and the average counts. The progress always
        // shows today's number: Home keeps showing live values.
        BigDecimal counted = facts.investedAssets();
        if (rules.measure(rank) == Measure.ROLLING_AVERAGE) {
            counted = counted.max(facts.investedAssetsAverage());
        }
        return decided(
                stale,
                false,
                somethingToCount && counted.compareTo(target) >= 0,
                new Target(cents(facts.investedAssets()), target),
                null);
    }

    /**
     * The invested assets a rank from Diamond to Legend asks for: its multiple of yearly spending
     * without debt payments. Empty while that spending is unknown.
     */
    public static Optional<BigDecimal> livableTarget(
            Rank rank, Optional<BigDecimal> monthlySpendingWithoutDebtPayments, RankRules rules) {
        BigDecimal yearsOfMonths =
                BigDecimal.valueOf((long) rules.spendingMultiple(rank) * MONTHS_IN_A_YEAR);
        return monthlySpendingWithoutDebtPayments.map(
                spending -> target(spending.multiply(yearsOfMonths)));
    }

    /**
     * Puts the residence or rental-loan hint on one rank: the lowest from Diamond to Legend that
     * isn't met (failed or unverified), or Legend when all four are.
     */
    private static void addResidenceHint(Map<Rank, Status> statuses, RankFacts facts) {
        String hint;
        UUID accountId;
        if (facts.unchosenPropertyId() != null) {
            hint = CHOOSE_PRIMARY_RESIDENCE;
            accountId = facts.unchosenPropertyId();
        } else if (facts.unlinkedRentalId() != null) {
            hint = LINK_RENTAL_LOAN;
            accountId = facts.unlinkedRentalId();
        } else {
            return;
        }
        Rank carrier = Rank.LEGEND;
        for (Rank rank : RankRules.SCALED_TO_SPENDING) {
            if (!statuses.get(rank).met()) {
                carrier = rank;
                break;
            }
        }
        statuses.put(carrier, statuses.get(carrier).withHint(hint, accountId));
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
    public static Optional<BigDecimal> goldTarget(
            Optional<BigDecimal> monthlySpending, RankRules rules) {
        return monthlySpending.map(
                spending -> target(spending.multiply(BigDecimal.valueOf(rules.spendingMonths()))));
    }

    /** Debts that count: {@code CardDebt} said it is debt, and there is a balance. */
    private static List<Debt> owed(List<Debt> debts) {
        return debts.stream().filter(debt -> debt.isDebt() && debt.balance().signum() > 0).toList();
    }

    private static Remaining remaining(List<Debt> debts) {
        return new Remaining(debts.size(), cents(total(debts)));
    }

    static BigDecimal total(List<Debt> debts) {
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
