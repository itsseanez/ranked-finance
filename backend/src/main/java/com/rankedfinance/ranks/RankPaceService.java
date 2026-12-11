package com.rankedfinance.ranks;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.ranks.RankFacts.Debt;
import com.rankedfinance.ranks.RankFacts.HabitWindow;
import com.rankedfinance.ranks.RankFactsService.CountedDay;
import com.rankedfinance.ranks.RankFactsService.DayBalances;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Estimates when each unreached rank would be reached, from the pace of the last six complete
 * months of real balances. It reads only that window (never full history) and decides nothing about
 * a rank: today's facts and result come in, and {@link RankProjection} does the date math.
 *
 * <p>A month's value is the balance on its last day. The pace of a measure is (last month-end minus
 * first month-end) over the months between them, from the month-ends in the window that have any
 * snapshot row; with fewer than two of those, every unreached rank is {@code unknown}. Only the
 * accounts with a balance at both of those month-ends are paced (see {@link #spanning}).
 */
@Service
public class RankPaceService {

    /**
     * How many complete months the pace reads. Part of how an estimate is made, not a rank rule, so
     * it is a constant here and not a row in {@code rank_definitions} (like {@code STALE_AFTER}).
     */
    static final int WINDOW_MONTHS = 6;

    /** The fewest month-ends that make a pace. */
    static final int MIN_MONTH_ENDS = 2;

    /**
     * One month-end in the window.
     *
     * @param month a {@code YearMonth} is a calendar month with no day, like "2026-11"
     */
    record MonthEnd(YearMonth month, DayBalances balances) {}

    /**
     * What the window holds.
     *
     * @param monthEnds the month-ends that have any snapshot row, oldest first
     * @param investedByDay money seen moving into investments each day, from the window's second
     *     month on
     * @param monthlyContributions the entered monthly contributions, which count as invested each
     *     month the way Platinum counts them
     * @param growingToday today's investment, retirement, HSA, and crypto balances
     */
    record History(
            List<MonthEnd> monthEnds,
            NavigableMap<LocalDate, BigDecimal> investedByDay,
            BigDecimal monthlyContributions,
            BigDecimal growingToday) {}

    private final RankFactsRepository repository;
    private final RankDefinitions definitions;
    private final AccountRepository accounts;
    private final UserRepository users;

    public RankPaceService(
            RankFactsRepository repository,
            RankDefinitions definitions,
            AccountRepository accounts,
            UserRepository users) {
        this.repository = repository;
        this.definitions = definitions;
        this.accounts = accounts;
        this.users = users;
    }

    /**
     * Each rank's estimated date, stacked. {@code facts} and {@code result} are today's; {@code
     * today} is the owner's date. Returns an entry for every rank.
     */
    public Map<Rank, Projection> project(
            UUID userId, RankFacts facts, RankResult result, LocalDate today) {
        RankRules rules = definitions.rules();
        Window window = window(today);

        List<Account> all = accounts.findAll(userId);
        String homeCurrency = users.homeCurrency(userId);
        boolean residenceAnswered = LegendAssets.residenceAnswered(users.ownsNoHome(userId), all);
        // From the first month-end through today: never further back.
        Map<LocalDate, Map<UUID, BigDecimal>> byDay =
                repository.balancesByDay(userId, window.from(), window.to());

        Map<LocalDate, CountedDay> counted = new LinkedHashMap<>();
        for (LocalDate end : window.monthEnds()) {
            CountedDay day =
                    RankFactsService.countedOn(
                            all, homeCurrency, byDay.getOrDefault(end, Map.of()), end, false);
            if (!day.balances().isEmpty()) {
                counted.put(end, day);
            }
        }
        Set<UUID> spanning = spanning(counted.values());
        List<MonthEnd> monthEnds = new ArrayList<>();
        if (!spanning.isEmpty()) {
            counted.forEach(
                    (end, day) ->
                            monthEnds.add(
                                    new MonthEnd(
                                            YearMonth.from(end),
                                            RankFactsService.balances(
                                                    only(day, spanning),
                                                    residenceAnswered,
                                                    rules.preTaxDiscount()))));
        }
        CountedDay now =
                RankFactsService.countedOn(
                        all, homeCurrency, byDay.getOrDefault(today, Map.of()), today, true);

        History history =
                new History(
                        monthEnds,
                        repository.investedByDay(
                                userId, window.from().plusDays(1), window.lastMonthEnd()),
                        repository.monthlyContributions(userId),
                        RankFactsService.balances(now, residenceAnswered, rules.preTaxDiscount())
                                .growingAssets());
        return project(facts, result, history, rules, today);
    }

    /**
     * The accounts with a balance at both the first and the last month-end. Only these are paced:
     * an account first seen partway through the window (a loan entered by hand last month, a new
     * savings account) would otherwise read as growth from 0. Today's numbers still count it. Empty
     * with fewer than two month-ends, or when no account spans them, which leaves no pace at all.
     */
    static Set<UUID> spanning(Collection<CountedDay> monthEnds) {
        if (monthEnds.size() < MIN_MONTH_ENDS) {
            return Set.of();
        }
        List<CountedDay> days = List.copyOf(monthEnds);
        Set<UUID> ids = new HashSet<>(days.getFirst().balances().keySet());
        ids.retainAll(days.getLast().balances().keySet());
        return ids;
    }

    /** The same day, keeping only the given accounts. */
    private static CountedDay only(CountedDay day, Set<UUID> ids) {
        Map<UUID, BigDecimal> balances = new HashMap<>(day.balances());
        balances.keySet().retainAll(ids);
        return new CountedDay(
                day.accounts().stream().filter(a -> ids.contains(a.id())).toList(), balances);
    }

    /**
     * The days the pace reads: the last day of each of the {@value #WINDOW_MONTHS} complete months
     * before {@code today}'s month, oldest first, and the balance range {@code from} the first of
     * them {@code to} today. Pure; this is what keeps a request off full history.
     */
    record Window(LocalDate from, LocalDate to, List<LocalDate> monthEnds) {

        LocalDate lastMonthEnd() {
            return monthEnds.getLast();
        }
    }

    static Window window(LocalDate today) {
        YearMonth lastMonth = YearMonth.from(today).minusMonths(1);
        List<LocalDate> monthEnds = new ArrayList<>();
        for (YearMonth month = lastMonth.minusMonths(WINDOW_MONTHS - 1L);
                !month.isAfter(lastMonth);
                month = month.plusMonths(1)) {
            monthEnds.add(month.atEndOfMonth());
        }
        return new Window(monthEnds.getFirst(), today, List.copyOf(monthEnds));
    }

    /** The same from what was read. Pure: no database and no clock. */
    static Map<Rank, Projection> project(
            RankFacts facts, RankResult result, History history, RankRules rules, LocalDate today) {
        Map<Rank, OwnProjection> own = new EnumMap<>(Rank.class);
        List<MonthEnd> monthEnds = history.monthEnds();
        if (monthEnds.size() < MIN_MONTH_ENDS) {
            // Too little history: only what is met today is known.
            for (Rank rank : Rank.values()) {
                own.put(
                        rank,
                        met(result, rank) ? OwnProjection.reached() : OwnProjection.unknown());
            }
            return RankProjection.stack(own, today);
        }
        Pace pace = new Pace(monthEnds);

        // Iron has nothing to pace: it is met or it isn't.
        own.put(
                Rank.IRON,
                met(result, Rank.IRON) ? OwnProjection.reached() : OwnProjection.unknown());

        BigDecimal fundPace = pace.of(DayBalances::emergencyFund);
        own.put(
                Rank.BRONZE,
                decide(
                        result,
                        Rank.BRONZE,
                        RankProjection.monthsAtPace(
                                facts.emergencyFund(), rules.emergencyFund(), fundPace)));

        // A debt falling to 0: value is minus the debt, and the pace is the monthly drop.
        BigDecimal silverDrop =
                pace.of(b -> RankEvaluator.total(RankEvaluator.silverDebt(b.debts(), rules)))
                        .negate();
        BigDecimal silverDebt = RankEvaluator.total(RankEvaluator.silverDebt(facts.debts(), rules));
        own.put(
                Rank.SILVER,
                decide(
                        result,
                        Rank.SILVER,
                        RankProjection.monthsAtPace(
                                silverDebt.negate(), BigDecimal.ZERO, silverDrop)));

        Optional<BigDecimal> goldTarget = RankEvaluator.goldTarget(facts.monthlySpending(), rules);
        own.put(
                Rank.GOLD,
                goldTarget.isEmpty()
                        ? unknownUnlessMet(result, Rank.GOLD)
                        : decide(
                                result,
                                Rank.GOLD,
                                RankProjection.monthsAtPace(
                                        facts.emergencyFund(), goldTarget.get(), fundPace)));

        Optional<LocalDate> investingFloor = investingFloor(facts, rules, today);
        own.put(Rank.PLATINUM, platinum(facts, result, rules, pace, investingFloor));

        // Diamond to Legend: invested balances grow; cash and rental equity get their pace.
        BigDecimal months = BigDecimal.valueOf(pace.months());
        BigDecimal investedAdditions =
                seenInvested(history, monthEnds.getFirst().month(), monthEnds.getLast().month())
                        .divide(months, MathContext.DECIMAL64)
                        .add(history.monthlyContributions());
        BigDecimal otherAdditions = pace.of(b -> b.investedAssets().subtract(b.growingAssets()));
        BigDecimal invested = history.growingToday();
        BigDecimal other = facts.investedAssets().subtract(invested);
        for (Rank rank : RankRules.SCALED_TO_SPENDING) {
            Optional<BigDecimal> target =
                    RankEvaluator.livableTarget(
                            rank, facts.monthlySpendingWithoutDebtPayments(), rules);
            own.put(
                    rank,
                    target.isEmpty()
                            ? unknownUnlessMet(result, rank)
                            : decide(
                                    result,
                                    rank,
                                    RankProjection.monthsWithGrowth(
                                            invested,
                                            other,
                                            investedAdditions,
                                            otherAdditions,
                                            rules.annualGrowth(),
                                            target.get())));
        }

        Map<Rank, Projection> stacked = RankProjection.stack(own, today);
        // Platinum's investing part is a date, not a month count: no PROJECTED date from Platinum
        // up can come before it. This is stacking, applied to the one part months can't express.
        investingFloor.ifPresent(floor -> raiseToFloor(stacked, floor));
        return stacked;
    }

    /**
     * Moves every PROJECTED date from Platinum up that falls before {@code floor} onto it. In
     * practice only Platinum lands there (its debt part already met), along with any rank above it
     * whose own rule is already met and so takes Platinum's date: any rank above it with a positive
     * month count is at least a month out, past the end of this month. Changes {@code stacked} in
     * place.
     */
    static void raiseToFloor(Map<Rank, Projection> stacked, LocalDate floor) {
        for (Rank rank : Rank.values()) {
            Projection projection = stacked.get(rank);
            if (rank.compareTo(Rank.PLATINUM) >= 0
                    && projection.outcome() == ProjectionOutcome.PROJECTED
                    && projection.projectedOn().isBefore(floor)) {
                stacked.put(
                        rank,
                        new Projection(
                                ProjectionOutcome.PROJECTED, floor, projection.unlocksWith()));
            }
        }
    }

    /**
     * Platinum's own estimate: the later of its debt part (the debts in its way falling to 0) and
     * its investing part. Gold's target, and so the cover for low-rate debt, is today's at every
     * month-end, because spending is held constant.
     */
    private static OwnProjection platinum(
            RankFacts facts,
            RankResult result,
            RankRules rules,
            Pace pace,
            Optional<LocalDate> investingFloor) {
        if (met(result, Rank.PLATINUM)) {
            return OwnProjection.reached();
        }
        // Paced on the debts in Platinum's way today, followed back through the window as a fixed
        // set. Judging each month-end afresh would let a low-rate loan drop out of the total when
        // savings grow to cover it (reading as paydown, too early a date) or jump back in when they
        // dip (reading as new debt). Pinned by platinumIsPacedOnTheDebtsInItsWayToday.
        List<Debt> inTheWayToday =
                RankEvaluator.platinumDebt(
                        facts.debts(), facts.emergencyFund(), facts.monthlySpending(), rules);
        // A Set of ids, like new Set(ids) in JS, for fast "is this one of them" checks.
        Set<UUID> ids = inTheWayToday.stream().map(Debt::id).collect(Collectors.toSet());
        BigDecimal drop =
                pace.of(
                                b ->
                                        RankEvaluator.total(
                                                b.debts().stream()
                                                        .filter(d -> ids.contains(d.id()))
                                                        .toList()))
                        .negate();
        BigDecimal debt = RankEvaluator.total(inTheWayToday);
        OptionalInt debtMonths = RankProjection.monthsAtPace(debt.negate(), BigDecimal.ZERO, drop);
        if (debtMonths.isEmpty()) {
            return OwnProjection.noPace(); // no pace wins over unknown
        }
        if (!hasIncome(facts)) {
            return OwnProjection.unknown();
        }
        if (debtMonths.getAsInt() == 0 && investingFloor.isEmpty()) {
            // Both parts pass, yet the rank isn't met today (a stale link or a missing APR).
            return OwnProjection.unknown();
        }
        // When the investing part is short, the floor is applied after stacking.
        return OwnProjection.inMonths(debtMonths.getAsInt());
    }

    /**
     * The earliest date Platinum's investing part can be met: empty when the last window already
     * met the invested share (or there is no income to judge, which {@link #platinum} reports as
     * unknown), otherwise the last day of the current month.
     */
    private static Optional<LocalDate> investingFloor(
            RankFacts facts, RankRules rules, LocalDate today) {
        if (!hasIncome(facts)) {
            return Optional.empty();
        }
        HabitWindow window = facts.investing().orElseThrow();
        if (RankEvaluator.investedEnough(window.income(), window.invested(), rules)) {
            return Optional.empty();
        }
        return Optional.of(YearMonth.from(today).atEndOfMonth());
    }

    private static boolean hasIncome(RankFacts facts) {
        return facts.investing().map(w -> w.income().signum() > 0).orElse(false);
    }

    /** Money seen moving into investments in the months after the first month-end, to the last. */
    private static BigDecimal seenInvested(History history, YearMonth first, YearMonth last) {
        return history
                .investedByDay()
                .subMap(first.plusMonths(1).atDay(1), true, last.atEndOfMonth(), true)
                .values()
                .stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * A rank's own estimate from a month count. Met today is reached. Zero months while not met
     * means the numbers already pass but the rank can't be confirmed (a stale link or a missing
     * APR), so there is no honest date: unknown.
     */
    private static OwnProjection decide(RankResult result, Rank rank, OptionalInt months) {
        if (met(result, rank)) {
            return OwnProjection.reached();
        }
        if (months.isPresent() && months.getAsInt() == 0) {
            return OwnProjection.unknown();
        }
        return OwnProjection.fromMonths(months);
    }

    private static OwnProjection unknownUnlessMet(RankResult result, Rank rank) {
        return met(result, rank) ? OwnProjection.reached() : OwnProjection.unknown();
    }

    /** The rank's own outcome today, not the stacked rank held: {@code stack} stacks afterwards. */
    private static boolean met(RankResult result, Rank rank) {
        return result.statuses().get(rank).met();
    }

    /** The average monthly change of a measure between the first and last month-ends. */
    private record Pace(MonthEnd first, MonthEnd last, long months) {

        Pace(List<MonthEnd> monthEnds) {
            this(
                    monthEnds.getFirst(),
                    monthEnds.getLast(),
                    // ChronoUnit.MONTHS.between counts whole months, like differenceInMonths.
                    ChronoUnit.MONTHS.between(
                            monthEnds.getFirst().month(), monthEnds.getLast().month()));
        }

        // A Function<A, B> is a one-argument function, like (a: A) => B in TypeScript.
        BigDecimal of(Function<DayBalances, BigDecimal> measure) {
            BigDecimal change =
                    measure.apply(last.balances()).subtract(measure.apply(first.balances()));
            // MathContext.DECIMAL64 keeps 16 significant digits, so 1,000.00 / 3 doesn't throw
            // for having no exact decimal answer.
            return change.divide(BigDecimal.valueOf(months), MathContext.DECIMAL64);
        }
    }
}
