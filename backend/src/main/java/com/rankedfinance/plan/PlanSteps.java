package com.rankedfinance.plan;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.plan.PlanSection.CashFlowSection;
import com.rankedfinance.plan.PlanSection.GoalGap;
import com.rankedfinance.plan.PlanSection.RankSection;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankBuffer;
import com.rankedfinance.ranks.RankEvaluator;
import com.rankedfinance.ranks.RankFacts;
import com.rankedfinance.ranks.RankFacts.Debt;
import com.rankedfinance.ranks.RankResult.Status;
import com.rankedfinance.ranks.RankRules;
import com.rankedfinance.ranks.RankToday;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Turns today's rank snapshot and the user's stored choices into the plan's route: the ranks
 * already reached, then rank sections and goal gaps in order, with any recovery first, and "spend
 * less than you bring in" above even that. Pure: no clock, no database. Every target comes from
 * {@link RankEvaluator}'s own helpers, so a step asks for exactly what its rank's rule reads.
 */
public final class PlanSteps {

    static final String KEEPS = "keeps";
    static final String EARNS_BACK = "earns_back";
    static final String SPEND_LESS = "spend_less_than_income";

    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private PlanSteps() {}

    /** The plan of a household that isn't spending more than it brings in. */
    public static PlanLayout build(
            RankToday today,
            List<PlanGoal> goals,
            Map<UUID, BigDecimal> goalBalances,
            PayoffOrder order,
            Map<UUID, LoanRoute> routes) {
        return build(today, goals, goalBalances, order, routes, Optional.empty());
    }

    /**
     * @param guard present when spending passed income two months in a row
     */
    public static PlanLayout build(
            RankToday today,
            List<PlanGoal> goals,
            Map<UUID, BigDecimal> goalBalances,
            PayoffOrder order,
            Map<UUID, LoanRoute> routes,
            Optional<SpendingGuard> guard) {
        Inputs in = new Inputs(today.facts(), today.rules(), payoffOrder(order), routes);

        List<Rank> reached = new ArrayList<>();
        today.held()
                .ifPresent(
                        held -> {
                            for (Rank rank : Rank.values()) {
                                if (rank.compareTo(held) <= 0 && status(today, rank).met()) {
                                    reached.add(rank);
                                }
                            }
                        });

        List<PlanStep> reachedSteps = new ArrayList<>();
        for (Rank rank : reached) {
            List<PlanStep> steps = steps(rank, today, in);
            // A met Iron or Silver builds no steps (paid-off debts aren't kept), so the reached
            // list still shows the rule that was finished.
            reachedSteps.addAll(steps.isEmpty() ? finished(rank) : steps);
        }

        Optional<Recovery> recovery = recovery(today, reached);
        Set<Rank> leading = new HashSet<>(reached);
        recovery.ifPresent(r -> leading.add(r.rank()));

        List<PlanSection> route = new ArrayList<>();
        guard.ifPresent(g -> route.add(new CashFlowSection(spendLess(g))));
        recovery.ifPresent(
                r -> {
                    List<PlanStep> tagged =
                            steps(r.rank(), today, in).stream()
                                    .map(
                                            s ->
                                                    s.done()
                                                            ? s
                                                            : s.recovering(
                                                                    r.tag(),
                                                                    r.daysLeft(),
                                                                    r.kept()))
                                    .toList();
                    route.add(new RankSection(r.rank(), tagged, true));
                });

        // Goals in a reached rank's gap (or before every rank) lead the route, earlier gaps first.
        List<PlanGoal> leadingGoals =
                goals.stream()
                        .filter(g -> g.afterRank() == null || leading.contains(g.afterRank()))
                        .sorted(
                                Comparator.comparingInt(
                                                (PlanGoal g) ->
                                                        g.afterRank() == null
                                                                ? -1
                                                                : g.afterRank().ordinal())
                                        .thenComparingInt(PlanGoal::position))
                        .toList();
        if (!leadingGoals.isEmpty()) {
            Rank after = reached.isEmpty() ? null : reached.getLast();
            route.add(new GoalGap(after, goalSteps(leadingGoals, goalBalances, today.today())));
        }

        for (Rank rank : Rank.values()) {
            if (leading.contains(rank)) {
                continue;
            }
            route.add(new RankSection(rank, steps(rank, today, in)));
            List<PlanGoal> gap =
                    goals.stream()
                            .filter(g -> g.afterRank() == rank)
                            .sorted(Comparator.comparingInt(PlanGoal::position))
                            .toList();
            if (!gap.isEmpty()) {
                route.add(new GoalGap(rank, goalSteps(gap, goalBalances, today.today())));
            }
        }
        return new PlanLayout(reached, reachedSteps, route);
    }

    /** Average spending as {@code current}, and the average income it has to get under. */
    static PlanStep spendLess(SpendingGuard guard) {
        return new PlanStep(
                "cash_flow:" + SPEND_LESS,
                null,
                SPEND_LESS,
                0,
                0,
                null,
                guard.averageSpending(),
                guard.averageIncome(),
                null,
                null,
                null,
                null,
                false,
                null,
                null,
                null,
                null,
                null);
    }

    /** The parts of the inputs every rank method reads. */
    private record Inputs(
            RankFacts facts,
            RankRules rules,
            Comparator<Debt> payoffOrder,
            Map<UUID, LoanRoute> routes) {}

    /**
     * @param rank the rank whose failing steps go first (the cause)
     * @param kept the rank those steps keep or earn back, which can be above {@code rank}
     */
    private record Recovery(Rank rank, String tag, Integer daysLeft, Rank kept) {}

    /**
     * The rank whose failing steps go first: the cause of the 14-day warning, or else, after a
     * drop, the lowest rank at or below the dropped one that isn't met today.
     */
    private static Optional<Recovery> recovery(RankToday today, List<Rank> reached) {
        if (today.atRisk().isPresent()) {
            RankBuffer.AtRisk atRisk = today.atRisk().get();
            return Optional.of(
                    new Recovery(atRisk.causeRank(), KEEPS, atRisk.daysLeft(), atRisk.rank()));
        }
        return today.droppedFrom()
                .flatMap(
                        dropped -> {
                            for (Rank rank : Rank.values()) {
                                if (rank.compareTo(dropped) > 0) {
                                    break;
                                }
                                if (!reached.contains(rank) && !status(today, rank).met()) {
                                    return Optional.of(
                                            new Recovery(rank, EARNS_BACK, null, dropped));
                                }
                            }
                            return Optional.empty();
                        });
    }

    private static List<PlanStep> steps(Rank rank, RankToday today, Inputs in) {
        List<PlanStep> steps =
                switch (rank) {
                    case IRON -> iron(in);
                    case BRONZE -> bronze(in);
                    case SILVER -> silver(in);
                    case GOLD -> gold(in);
                    case PLATINUM -> platinum(in);
                    case DIAMOND, MASTER, GRANDMASTER, LEGEND ->
                            livable(rank, status(today, rank), in);
                };
        List<PlanStep> numbered = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            numbered.add(steps.get(i).numbered(i + 1, steps.size()));
        }
        return numbered;
    }

    private static List<PlanStep> iron(Inputs in) {
        if (in.facts().hasCountedAccount()) {
            return List.of();
        }
        return List.of(action(Rank.IRON, "add_account"));
    }

    private static List<PlanStep> bronze(Inputs in) {
        if (!in.facts().hasEmergencyFundAccount()) {
            return List.of(action(Rank.BRONZE, "choose_emergency_fund"));
        }
        return List.of(saveEmergencyFund(Rank.BRONZE, Optional.of(in.rules().emergencyFund()), in));
    }

    /** One step per debt in the way of Silver, in payoff order; a debt with no APR is last. */
    private static List<PlanStep> silver(Inputs in) {
        return RankEvaluator.silverDebt(in.facts().debts(), in.rules()).stream()
                .sorted(in.payoffOrder())
                .map(
                        debt ->
                                debt.apr() == null
                                        ? debtStep(Rank.SILVER, "enter_apr", debt, false, null)
                                        : debtStep(Rank.SILVER, "pay_off_debt", debt, false, null))
                .toList();
    }

    private static List<PlanStep> gold(Inputs in) {
        return List.of(
                saveEmergencyFund(
                        Rank.GOLD,
                        RankEvaluator.goldTarget(in.facts().monthlySpending(), in.rules()),
                        in));
    }

    /**
     * One step per debt in the way of Platinum, in payoff order, leaving out those Silver already
     * asks to pay off; then each covered low-rate loan, done.
     */
    private static List<PlanStep> platinum(Inputs in) {
        RankFacts facts = in.facts();
        RankRules rules = in.rules();
        Set<UUID> silverDebt = new HashSet<>();
        RankEvaluator.silverDebt(facts.debts(), rules).forEach(d -> silverDebt.add(d.id()));
        List<Debt> inTheWay =
                RankEvaluator.platinumDebt(
                        facts.debts(), facts.emergencyFund(), facts.monthlySpending(), rules);
        Set<UUID> inTheWayIds = new HashSet<>();
        inTheWay.forEach(d -> inTheWayIds.add(d.id()));
        Optional<BigDecimal> goldTarget = RankEvaluator.goldTarget(facts.monthlySpending(), rules);

        List<PlanStep> steps = new ArrayList<>();
        // Platinum covers low-rate loans all or nothing, so each build-cover step also covers
        // every build-cover loan before it in the route.
        BigDecimal coverSoFar = BigDecimal.ZERO;
        List<Debt> ordered =
                inTheWay.stream()
                        .filter(debt -> !silverDebt.contains(debt.id()))
                        .sorted(in.payoffOrder())
                        .toList();
        for (Debt debt : ordered) {
            if (!isLowRate(debt, rules)) {
                steps.add(debtStep(Rank.PLATINUM, "pay_off_debt", debt, false, null));
            } else if (in.routes().get(debt.id()) == LoanRoute.BUILD_COVER) {
                coverSoFar = coverSoFar.add(debt.balance());
                steps.add(buildCover(debt, coverSoFar, goldTarget, in));
            } else {
                steps.add(
                        debtStep(
                                Rank.PLATINUM,
                                "pay_off_debt",
                                debt,
                                false,
                                LoanRoute.PAY_OFF.key()));
            }
        }
        owed(facts.debts()).stream()
                .filter(debt -> debt.type() != DebtType.MORTGAGE && isLowRate(debt, rules))
                .filter(debt -> !inTheWayIds.contains(debt.id()))
                .sorted(in.payoffOrder())
                .forEach(debt -> steps.add(debtStep(Rank.PLATINUM, "covered", debt, true, null)));
        return steps;
    }

    /**
     * Grow the emergency fund beyond Gold's target until it matches the balances of every
     * build-cover loan up to and including this one ({@code coverSoFar}), in route order. Loans on
     * the pay-off route aren't counted: the plan pays them off instead.
     */
    private static PlanStep buildCover(
            Debt debt, BigDecimal coverSoFar, Optional<BigDecimal> goldTarget, Inputs in) {
        BigDecimal current = cents(in.facts().emergencyFund());
        BigDecimal target = goldTarget.map(t -> cents(t.add(coverSoFar))).orElse(null);
        return new PlanStep(
                id(Rank.PLATINUM, "build_cover", debt.id()),
                Rank.PLATINUM,
                "build_cover",
                0,
                0,
                debt.id(),
                current,
                target,
                debt.apr(),
                target == null ? RankEvaluator.NEEDS_SPENDING_HISTORY : null,
                null,
                null,
                target != null && current.compareTo(target) >= 0,
                null,
                null,
                null,
                LoanRoute.BUILD_COVER.key(),
                null);
    }

    /** Diamond to Legend: one step, the rank's multiple of yearly spending invested. */
    private static List<PlanStep> livable(Rank rank, Status status, Inputs in) {
        Optional<BigDecimal> target =
                RankEvaluator.livableTarget(
                        rank, in.facts().monthlySpendingWithoutDebtPayments(), in.rules());
        return List.of(
                new PlanStep(
                        id(rank, "reach_livable", null),
                        rank,
                        "reach_livable",
                        0,
                        0,
                        null,
                        cents(in.facts().investedAssets()),
                        target.orElse(null),
                        null,
                        target.isEmpty() ? RankEvaluator.NEEDS_SPENDING_HISTORY : null,
                        status.hint(),
                        status.hintAccountId(),
                        status.met(),
                        null,
                        null,
                        null,
                        null,
                        null));
    }

    private static PlanStep saveEmergencyFund(Rank rank, Optional<BigDecimal> target, Inputs in) {
        BigDecimal current = cents(in.facts().emergencyFund());
        return new PlanStep(
                id(rank, "save_emergency_fund", null),
                rank,
                "save_emergency_fund",
                0,
                0,
                emergencyFundAccount(in.facts()),
                current,
                target.orElse(null),
                null,
                target.isEmpty() ? RankEvaluator.NEEDS_SPENDING_HISTORY : null,
                null,
                null,
                target.isPresent() && current.compareTo(target.get()) >= 0,
                null,
                null,
                null,
                null,
                null);
    }

    /**
     * The one cash account marked as the emergency fund, so its step can name it; null with none or
     * with several, where the step speaks of "your emergency fund".
     */
    private static UUID emergencyFundAccount(RankFacts facts) {
        List<UUID> marked =
                facts.accounts().stream()
                        .filter(a -> a.kind() == AccountKind.CASH && a.emergencyFund())
                        .map(RankFacts.FactAccount::id)
                        .toList();
        return marked.size() == 1 ? marked.getFirst() : null;
    }

    /** A step about one debt: its balance is {@code current}, and the target is zero. */
    private static PlanStep debtStep(
            Rank rank, String action, Debt debt, boolean done, String route) {
        return new PlanStep(
                id(rank, action, debt.id()),
                rank,
                action,
                0,
                0,
                debt.id(),
                debt.balance(),
                ZERO,
                debt.apr(),
                null,
                null,
                null,
                done,
                null,
                null,
                null,
                route,
                null);
    }

    /** A step that is something to do, not an amount to reach. */
    /** The one done step a reached rank shows when its rule left nothing to list. */
    private static List<PlanStep> finished(Rank rank) {
        return switch (rank) {
            case IRON -> List.of(action(Rank.IRON, "add_account").finished());
            case SILVER -> List.of(action(Rank.SILVER, "no_high_interest_debt").finished());
            default -> List.of();
        };
    }

    private static PlanStep action(Rank rank, String action) {
        return new PlanStep(
                id(rank, action, null),
                rank,
                action,
                0,
                0,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                null,
                null,
                null,
                null,
                null);
    }

    /**
     * A goal is done once its account holds the amount. A life event with nothing to save for is
     * done once real spending has replaced its cost change.
     */
    private static List<PlanStep> goalSteps(
            List<PlanGoal> goals, Map<UUID, BigDecimal> balances, LocalDate today) {
        return goals.stream()
                .map(
                        goal -> {
                            boolean nothingToSave = goal.isPureCostChange();
                            BigDecimal current =
                                    nothingToSave || goal.accountId() == null
                                            ? null
                                            : balances.get(goal.accountId());
                            boolean done =
                                    nothingToSave
                                            ? goal.isCostChangeRetired(today)
                                            : current != null
                                                    && current.compareTo(goal.targetAmount()) >= 0;
                            return new PlanStep(
                                    goal.id().toString(),
                                    null,
                                    "goal",
                                    0,
                                    0,
                                    goal.accountId(),
                                    current,
                                    goal.targetAmount(),
                                    null,
                                    null,
                                    null,
                                    null,
                                    done,
                                    null,
                                    null,
                                    null,
                                    null,
                                    goal);
                        })
                .toList();
    }

    /**
     * Highest APR first breaks ties by the smaller balance; smallest balance first breaks ties by
     * the higher APR. A debt with no APR always goes last, and the account id settles the rest, so
     * the order never depends on the input's order.
     */
    private static Comparator<Debt> payoffOrder(PayoffOrder order) {
        Comparator<Debt> aprLast = Comparator.comparing((Debt d) -> d.apr() == null);
        Comparator<Debt> aprDescending =
                Comparator.comparing(
                        Debt::apr, Comparator.nullsLast(Comparator.<BigDecimal>reverseOrder()));
        Comparator<Debt> balance = Comparator.comparing(Debt::balance);
        Comparator<Debt> rest =
                order == PayoffOrder.SMALLEST_BALANCE
                        ? balance.thenComparing(aprDescending)
                        : aprDescending.thenComparing(balance);
        return aprLast.thenComparing(rest).thenComparing(Debt::id);
    }

    private static boolean isLowRate(Debt debt, RankRules rules) {
        return debt.apr() != null && debt.apr().compareTo(rules.coverBelowApr()) < 0;
    }

    /** Debts that count: {@code CardDebt} said it is debt, and there is a balance. */
    private static List<Debt> owed(List<Debt> debts) {
        return debts.stream().filter(d -> d.isDebt() && d.balance().signum() > 0).toList();
    }

    private static Status status(RankToday today, Rank rank) {
        return today.result().statuses().get(rank);
    }

    private static String id(Rank rank, String action, UUID accountId) {
        String id = rank.key() + ":" + action;
        return accountId == null ? id : id + ":" + accountId;
    }

    private static BigDecimal cents(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}
