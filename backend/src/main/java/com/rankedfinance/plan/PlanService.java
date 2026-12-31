package com.rankedfinance.plan;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NetWorthCounting;
import com.rankedfinance.categories.Category;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.plan.PlanWaterfall.WaterfallInputs;
import com.rankedfinance.ranks.Outcome;
import com.rankedfinance.ranks.Projection;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankDefinitions;
import com.rankedfinance.ranks.RankRules;
import com.rankedfinance.ranks.RankService;
import com.rankedfinance.ranks.RankToday;
import com.rankedfinance.user.HouseholdRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The household's plan (one per household): reads today's route with its dates, and validates and
 * applies the plan choices of anyone in it. It reads the shared accounts only, like the rank. Every
 * write takes the household's write lock.
 */
@Service
public class PlanService {

    private static final int MAX_NAME_LENGTH = 80;
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999.99");
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private final PlanRepository repository;
    private final AccountRepository accounts;
    private final RankDefinitions rankDefinitions;
    private final HouseholdWriteLock writeLock;
    private final RankService rankService;
    private final IncomeSourceRepository incomeSources;
    private final IncomeDepositRepository incomeDeposits;
    private final IncomeSourceService income;
    private final CategoryRepository categories;
    private final HouseholdRepository households;
    private final Clock clock;

    public PlanService(
            PlanRepository repository,
            AccountRepository accounts,
            RankDefinitions rankDefinitions,
            HouseholdWriteLock writeLock,
            RankService rankService,
            IncomeSourceRepository incomeSources,
            IncomeDepositRepository incomeDeposits,
            IncomeSourceService income,
            CategoryRepository categories,
            HouseholdRepository households,
            Clock clock) {
        this.repository = repository;
        this.accounts = accounts;
        this.rankDefinitions = rankDefinitions;
        this.writeLock = writeLock;
        this.rankService = rankService;
        this.incomeSources = incomeSources;
        this.incomeDeposits = incomeDeposits;
        this.income = income;
        this.categories = categories;
        this.households = households;
        this.clock = clock;
    }

    /** {@code viewerId} is who is asking: the goal's account must be one they see. */
    @Transactional
    public UUID createGoal(UUID householdId, UUID viewerId, GoalRequest request) {
        writeLock.lock(householdId);
        String name = parseName(request.name());
        BigDecimal amount = parseAmount(request.targetAmount());
        BigDecimal costChange =
                request.monthlyCostChange() == null
                        ? ZERO
                        : parseCostChange(request.monthlyCostChange());
        LifeEventPreset preset =
                request.eventPreset() == null ? null : parsePreset(request.eventPreset());
        checkEffect(amount, costChange, request.targetDate());
        if (amount.signum() == 0 && request.accountId() != null) {
            throw nothingToSave();
        }
        checkGoalAccount(householdId, viewerId, request.accountId());
        return repository.insertGoal(
                householdId,
                new PlanGoal.Details(
                        name,
                        amount,
                        request.targetDate(),
                        request.accountId(),
                        preset,
                        costChange,
                        null),
                parseRank(request.afterRank()));
    }

    @Transactional
    public void updateGoal(UUID householdId, UUID viewerId, UUID id, GoalUpdateRequest request) {
        writeLock.lock(householdId);
        PlanGoal goal = find(householdId, id);
        String name = request.name() == null ? goal.name() : parseName(request.name());
        BigDecimal amount =
                request.targetAmount() == null
                        ? goal.targetAmount()
                        : parseAmount(request.targetAmount());
        BigDecimal costChange =
                request.monthlyCostChange() == null
                        ? goal.monthlyCostChange()
                        : parseCostChange(request.monthlyCostChange());
        LifeEventPreset preset = goal.eventPreset();
        if (Boolean.TRUE.equals(request.clearEventPreset())) {
            preset = null;
        } else if (request.eventPreset() != null) {
            preset = parsePreset(request.eventPreset());
        }
        LocalDate date =
                Boolean.TRUE.equals(request.clearTargetDate())
                        ? null
                        : request.targetDate() != null ? request.targetDate() : goal.targetDate();
        checkEffect(amount, costChange, date);
        UUID accountId = goal.accountId();
        boolean newAccount =
                request.accountId() != null && !request.accountId().equals(goal.accountId());
        if (Boolean.TRUE.equals(request.clearAccount())) {
            accountId = null;
        } else if (amount.signum() == 0) {
            if (newAccount) {
                throw nothingToSave();
            }
            accountId = null; // the one it saved into has nothing left to hold for it
        } else if (newAccount) {
            // The account the goal already has was allowed when it was linked; it may have closed
            // or become the emergency fund since, and that mustn't block a rename.
            checkGoalAccount(householdId, viewerId, request.accountId());
            accountId = request.accountId();
        }
        Rank afterRank = request.afterRank() == null ? null : parseRank(request.afterRank());
        repository.updateGoal(
                householdId,
                id,
                new PlanGoal.Details(
                        name,
                        amount,
                        date,
                        accountId,
                        preset,
                        costChange,
                        retiredOn(householdId, goal, request, costChange, date)));
        if (afterRank != null && afterRank != goal.afterRank()) {
            repository.moveGoal(householdId, id, afterRank, Integer.MAX_VALUE);
        }
    }

    /**
     * The day the goal's cost change is marked done, after this update: today when asked for, and
     * none once it is taken back, there is no change left, or the event moved to a later day than
     * today (it hasn't happened, so its estimate counts again).
     */
    private LocalDate retiredOn(
            UUID householdId,
            PlanGoal goal,
            GoalUpdateRequest request,
            BigDecimal costChange,
            LocalDate date) {
        Boolean retire = request.retireCostChange();
        if (costChange.signum() == 0) {
            if (Boolean.TRUE.equals(retire)) {
                throw ApiException.invalidField(
                        "retireCostChange", "This goal has no monthly cost change to mark done.");
            }
            return null;
        }
        if (retire != null) {
            return retire ? today(householdId) : null;
        }
        // With a cost change there is always a date (checkEffect).
        boolean movedLater = !date.equals(goal.targetDate()) && date.isAfter(today(householdId));
        return movedLater ? null : goal.costChangeRetiredOn();
    }

    /** Today by the household's clock; reads no rank. */
    private LocalDate today(UUID householdId) {
        return LocalDate.now(clock.withZone(households.timeZone(householdId)));
    }

    @Transactional
    public void deleteGoal(UUID householdId, UUID id) {
        writeLock.lock(householdId);
        if (!repository.deleteGoal(householdId, id)) {
            throw notFound();
        }
    }

    @Transactional
    public void moveGoal(UUID householdId, UUID id, GoalMoveRequest request) {
        writeLock.lock(householdId);
        Rank afterRank = parseRank(request.afterRank());
        if (!repository.moveGoal(householdId, id, afterRank, request.index())) {
            throw notFound();
        }
    }

    @Transactional
    public void setPayoffOrder(UUID householdId, PayoffOrderRequest request) {
        writeLock.lock(householdId);
        PayoffOrder order;
        try {
            order = PayoffOrder.of(request.payoffOrder());
        } catch (RuntimeException e) {
            throw ApiException.invalidField("payoffOrder", "Unknown payoff order.");
        }
        repository.setPayoffOrder(householdId, order);
    }

    /** {@code viewerId} is who is asking: the loan must be one they see. */
    @Transactional
    public void setRoute(
            UUID householdId, UUID viewerId, UUID accountId, LoanRouteRequest request) {
        writeLock.lock(householdId);
        if (request.route() == null) {
            repository.clearRoute(householdId, accountId);
            return;
        }
        LoanRoute route;
        try {
            route = LoanRoute.of(request.route());
        } catch (IllegalArgumentException e) {
            throw ApiException.invalidField("route", "Unknown route.");
        }
        BigDecimal coverBelowApr = rankDefinitions.rules().coverBelowApr();
        Account loan =
                accounts.findById(householdId, viewerId, accountId)
                        .orElseThrow(PlanService::notFound);
        if (loan.isPrivate()) {
            // A private loan counts toward no household rank, so the plan has no step for it.
            throw ApiException.invalidField("route", "A private loan isn't part of the plan.");
        }
        if (loan.closedOn() != null
                || loan.kind() != AccountKind.DEBT
                || loan.apr() == null
                || loan.apr().compareTo(coverBelowApr) >= 0) {
            throw ApiException.invalidField(
                    "route",
                    "Only a loan under "
                            + coverBelowApr.stripTrailingZeros().toPlainString()
                            + "% can be covered.");
        }
        repository.setRoute(householdId, accountId, route);
    }

    /**
     * The household's Plan page: today's route, dated by the waterfall. Reads only; never changes a
     * rank.
     */
    public PlanResponse plan(UUID householdId) {
        RankToday rankToday = rankService.today(householdId);
        List<IncomeSource> sources = incomeSources.active(householdId);
        Computed plan = compute(householdId, rankToday, freeMoney(rankToday, sources));
        RankToday today = plan.today();
        UnreachableOptions.Inputs late =
                new UnreachableOptions.Inputs(
                        plan.layout(),
                        plan.dates(),
                        plan.inputs(),
                        sources,
                        today.flows(),
                        today.today());
        // Most plans name no category, so the names are read only for one that does.
        boolean namesCategories =
                plan.guard().isPresent() || !UnreachableOptions.unreachable(late).isEmpty();
        Map<String, String> names = namesCategories ? categoryNames() : Map.of();
        return PlanViews.response(
                new PlanViews.Inputs(
                        today.currency(),
                        plan.order(),
                        plan.free(),
                        plan.layout(),
                        plan.dates(),
                        plan.accounts(),
                        today.today(),
                        new PlanViews.Income(
                                sources,
                                income.earnerNames(householdId, sources),
                                extraPay(householdId, plan, sources),
                                WorkMoreCalculator.calculate(
                                        sources,
                                        plan.layout(),
                                        plan.outcomes(),
                                        plan.inputs(),
                                        today.today())),
                        plan.guard().isPresent()
                                ? SpendingGuard.detect(today.flows(), names)
                                : Optional.empty(),
                        UnreachableOptions.of(late, names),
                        LifeEvents.goldAfterEvent(plan.goals(), today)));
    }

    private Map<String, String> categoryNames() {
        return categories.findAll().stream()
                .collect(Collectors.toMap(Category::key, Category::name));
    }

    /**
     * This month's extra pay so far, or last month's. Only this month's deposits are read, and only
     * when there is steady pay to compare them with; last month is in the monthly totals already.
     */
    private Optional<ExtraPay> extraPay(
            UUID householdId, Computed plan, List<IncomeSource> sources) {
        if (sources.isEmpty()) {
            return Optional.empty();
        }
        LocalDate today = plan.today().today();
        YearMonth thisMonth = YearMonth.from(today);
        return ExtraPay.of(
                SteadyPay.totalMonthly(sources),
                incomeDeposits.earnedIncomeBetween(householdId, thisMonth.atDay(1), today),
                FreeMoney.incomeByMonth(plan.today().flows().monthlyTotals())
                        .getOrDefault(thisMonth.minusMonths(1), ZERO),
                plan.layout(),
                plan.outcomes(),
                plan.inputs(),
                today);
    }

    /**
     * Each rank's date from the plan, for the Ranks page; empty when free money is unknown, so the
     * pace is used instead. Reuses {@code today}, so the ranks are evaluated once per page. It
     * reads the active income sources but never the deposits or category names: extra pay, extra
     * shifts, and the options for a late goal are the Plan page's alone. While the plan first asks
     * to spend less than comes in, every rank not reached is at no pace.
     */
    public Optional<Map<Rank, Projection>> dates(UUID householdId, RankToday today) {
        Optional<FreeMoney> free = freeMoney(today, incomeSources.active(householdId));
        if (free.isEmpty()) {
            return Optional.empty(); // no need to read the goals and choices
        }
        Computed plan = compute(householdId, today, free);
        return Optional.of(plan.dates().ranks());
    }

    /**
     * The plan for {@code today}, laid out and dated.
     *
     * @param guard found without category names, which only the Plan page shows
     */
    private record Computed(
            RankToday today,
            List<PlanGoal> goals,
            PayoffOrder order,
            Optional<FreeMoney> free,
            PlanLayout layout,
            Map<Rank, Outcome> outcomes,
            WaterfallInputs inputs,
            WaterfallResult dates,
            Map<UUID, Account> accounts,
            Optional<SpendingGuard> guard) {}

    /**
     * Money free for the plan, from the months the facts were read for; empty with too few. Income
     * is the steady pay of the active sources, or the average of what came in without any.
     */
    private static Optional<FreeMoney> freeMoney(RankToday today, List<IncomeSource> sources) {
        RankToday.Flows flows = today.flows();
        if (!sources.isEmpty()) {
            return FreeMoney.withSteadyIncome(
                    SteadyPay.totalMonthly(sources),
                    flows.spendingMonths(),
                    flows.monthlyTotals(),
                    today.rules().minMonths());
        }
        return FreeMoney.of(
                flows.spendingMonths(),
                FreeMoney.incomeByMonth(flows.monthlyTotals()),
                flows.monthlyTotals(),
                today.rules().minMonths());
    }

    private Computed compute(UUID householdId, RankToday today, Optional<FreeMoney> free) {
        List<PlanGoal> goals = repository.goals(householdId);
        PayoffOrder order = repository.payoffOrder(householdId);
        Map<UUID, Account> byId = new HashMap<>();
        // Shared accounts only: the plan never names or counts a private account.
        for (Account account : accounts.findShared(householdId)) {
            byId.put(account.id(), account);
        }
        Optional<SpendingGuard> guard = SpendingGuard.detect(today.flows(), Map.of());
        PlanLayout layout =
                PlanSteps.build(
                        today,
                        goals,
                        goalBalances(goals, byId, today),
                        order,
                        repository.routes(householdId),
                        guard);

        RankRules rules = today.rules();
        RankToday.Flows flows = today.flows();
        Map<Rank, Outcome> outcomes = new EnumMap<>(Rank.class);
        today.result().statuses().forEach((rank, status) -> outcomes.put(rank, status.outcome()));
        WaterfallInputs inputs =
                new WaterfallInputs(
                        free,
                        flows.growingAssets(),
                        today.facts().investedAssets().subtract(flows.growingAssets()),
                        flows.monthlyContributions(),
                        rules.annualGrowth(),
                        LifeEvents.activeCostChanges(goals, today.today()),
                        rules.spendingMonths(),
                        livableYears(rules));
        WaterfallResult dates = PlanWaterfall.run(layout, outcomes, inputs, today.today());
        return new Computed(
                today, goals, order, free, layout, outcomes, inputs, dates, byId, guard);
    }

    private static Map<Rank, Integer> livableYears(RankRules rules) {
        Map<Rank, Integer> years = new EnumMap<>(Rank.class);
        for (Rank rank : EnumSet.range(Rank.DIAMOND, Rank.LEGEND)) {
            years.put(rank, rules.spendingMultiple(rank));
        }
        return years;
    }

    /**
     * Each linked goal's balance: its account's latest balance while net worth counts the account
     * (open, in the home currency, no open "same as" question), else 0: never converted 1:1. An
     * unlinked goal has no entry: it has nothing in it.
     */
    private static Map<UUID, BigDecimal> goalBalances(
            List<PlanGoal> goals, Map<UUID, Account> accounts, RankToday today) {
        Map<UUID, BigDecimal> balances = new HashMap<>();
        for (PlanGoal goal : goals) {
            if (goal.accountId() == null) {
                continue;
            }
            Account account = accounts.get(goal.accountId());
            BigDecimal balance =
                    account == null
                                    || account.balance() == null
                                    || !NetWorthCounting.counted(
                                            account, today.currency(), today.today())
                            ? ZERO
                            : account.balance();
            balances.put(goal.accountId(), balance);
        }
        return balances;
    }

    private PlanGoal find(UUID householdId, UUID id) {
        return repository.goal(householdId, id).orElseThrow(PlanService::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "Not found.");
    }

    private static String parseName(String value) {
        String name = value == null ? "" : value.strip();
        if (name.isEmpty()) {
            throw ApiException.invalidField("name", "Name can't be blank.");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw ApiException.invalidField(
                    "name", "Use " + MAX_NAME_LENGTH + " characters or fewer.");
        }
        if (name.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalidField("name", "Remove the control characters.");
        }
        return name;
    }

    /** What to save: 0 is allowed here, and {@link #checkEffect} says when. */
    private static BigDecimal parseAmount(String value) {
        BigDecimal amount = parseMoney("targetAmount", value);
        if (amount.signum() < 0) {
            throw ApiException.invalidField("targetAmount", "Enter an amount above zero.");
        }
        return amount;
    }

    /** Below 0 when a cost ends. */
    private static BigDecimal parseCostChange(String value) {
        return parseMoney("monthlyCostChange", value);
    }

    private static BigDecimal parseMoney(String field, String value) {
        BigDecimal amount;
        try {
            amount = new BigDecimal(value.strip());
        } catch (RuntimeException e) {
            throw ApiException.invalidField(field, "Enter an amount.");
        }
        if (amount.signum() == 0) {
            return ZERO; // "0e-999999999" would take a lot of memory to rescale
        }
        if (amount.stripTrailingZeros().scale() > 2 || amount.abs().compareTo(MAX_AMOUNT) > 0) {
            throw ApiException.invalidField(field, "Enter an amount in dollars and cents.");
        }
        return amount.setScale(2);
    }

    private static LifeEventPreset parsePreset(String key) {
        try {
            return LifeEventPreset.of(key);
        } catch (IllegalArgumentException e) {
            throw ApiException.invalidField("eventPreset", "Unknown life event.");
        }
    }

    /** A goal saves for something, changes monthly spending from a date on, or both. */
    private static void checkEffect(BigDecimal amount, BigDecimal costChange, LocalDate date) {
        if (amount.signum() == 0 && costChange.signum() == 0) {
            throw ApiException.invalidField(
                    "targetAmount", "Enter an amount above zero, or a monthly cost change.");
        }
        if (costChange.signum() != 0 && date == null) {
            throw ApiException.invalidField(
                    "targetDate", "Enter the date the monthly cost changes.");
        }
    }

    private static ApiException nothingToSave() {
        return ApiException.invalidField(
                "accountId", "A life event with nothing to save doesn't use an account.");
    }

    private static Rank parseRank(String key) {
        if (key == null) {
            return null;
        }
        try {
            return Rank.of(key);
        } catch (IllegalArgumentException e) {
            throw ApiException.invalidField("afterRank", "Unknown rank.");
        }
    }

    private void checkGoalAccount(UUID householdId, UUID viewerId, UUID accountId) {
        if (accountId == null) {
            return;
        }
        Account account = accounts.findById(householdId, viewerId, accountId).orElse(null);
        if (account == null || account.closedOn() != null) {
            throw ApiException.invalidField("accountId", "Choose one of your open accounts.");
        }
        if (account.isPrivate()) {
            // The plan is the household's, and a private account counts toward none of it.
            throw ApiException.invalidField(
                    "accountId", "A goal can't use a private account. Share it first.");
        }
        if (account.kind() == AccountKind.DEBT || account.emergencyFund()) {
            throw ApiException.invalidField(
                    "accountId", "A goal can't use your emergency fund or a debt.");
        }
    }
}
