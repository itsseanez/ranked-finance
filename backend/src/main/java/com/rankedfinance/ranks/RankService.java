package com.rankedfinance.ranks;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.ranks.RankBuffer.AtRisk;
import com.rankedfinance.ranks.RankBuffer.Day;
import com.rankedfinance.ranks.RankRepository.HistoryEntry;
import com.rankedfinance.ranks.RankRepository.State;
import com.rankedfinance.ranks.RankResult.None;
import com.rankedfinance.ranks.RankResult.Progress;
import com.rankedfinance.ranks.RankResult.Remaining;
import com.rankedfinance.ranks.RankResult.Status;
import com.rankedfinance.ranks.RankResult.Target;
import com.rankedfinance.user.HouseholdRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Builds the Ranks page. The rank held, the "at risk" warning, and the history come from the stored
 * rows that {@link RankDaily} wrote; each rank's progress comes from today's numbers. It only
 * reads: it never stores a day, changes the rank, or replays history.
 */
@Service
public class RankService {

    private static final Logger log = LoggerFactory.getLogger(RankService.class);
    private static final int HISTORY_LIMIT = 50;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final RankRepository ranks;
    private final RankFactsService facts;
    private final RankPaceService pace;
    private final HouseholdRepository households;
    private final Clock clock;
    // A lazy, optional lookup (like a dynamic import): ranks starts with no plan bean present.
    private final ObjectProvider<RankDates> dates;

    public RankService(
            RankRepository ranks,
            RankFactsService facts,
            RankPaceService pace,
            HouseholdRepository households,
            Clock clock,
            ObjectProvider<RankDates> dates) {
        this.ranks = ranks;
        this.facts = facts;
        this.pace = pace;
        this.households = households;
        this.clock = clock;
        this.dates = dates;
    }

    /** What was read for one page: today's snapshot plus the stored rows behind it. */
    private record Loaded(
            RankToday today,
            Optional<State> state,
            List<Day> days,
            Map<Rank, Integer> countable,
            List<HistoryEntry> history,
            Map<UUID, AtRiskAccountView> accounts) {}

    /** The household's snapshot today, without any date estimate. */
    public RankToday today(UUID householdId) {
        return load(householdId).today();
    }

    /** The household's Ranks page: one rank, the same for everyone in it. */
    public RanksResponse ranks(UUID householdId) {
        Loaded loaded = load(householdId);
        RankToday today = loaded.today();
        return response(
                loaded.state(),
                loaded.days(),
                loaded.countable(),
                loaded.history(),
                today.result(),
                projections(householdId, today),
                today.rules(),
                today.currency(),
                loaded.accounts());
    }

    private Loaded load(UUID householdId) {
        // "Today" is the household's date, not the server's.
        LocalDate today = LocalDate.now(clock.withZone(households.timeZone(householdId)));
        RankFactsService.Context context = facts.context(householdId, today, today, today);
        RankRules rules = context.rules();
        RankFacts todayFacts = facts.factsFor(context, today);
        RankResult result = RankEvaluator.evaluate(todayFacts, rules);
        Optional<State> state = ranks.state(householdId);
        // A met day only pauses a countdown, so it can reach back further than its grace; days
        // before a rank was first held never count against it (see RankDaily.advance).
        List<Day> days = ranks.lastDays(householdId, rules.lookbackDays());
        Map<Rank, Integer> countable =
                RankBuffer.countable(
                        ranks.lastDates(householdId, rules.lookbackDays()),
                        ranks.firstHeld(householdId));
        List<HistoryEntry> history = ranks.history(householdId, HISTORY_LIMIT);
        Optional<Rank> held = state.flatMap(State::rank);
        RankToday snapshot =
                new RankToday(
                        today,
                        todayFacts,
                        result,
                        rules,
                        held,
                        RankBuffer.atRisk(held, days, rules, countable),
                        droppedFrom(history, held),
                        context.homeCurrency(),
                        facts.flows(context, today));
        return new Loaded(snapshot, state, days, countable, history, accountViews(context));
    }

    /**
     * The rank held before the newest drop, while the held rank is still below it. A drop row
     * records the rank dropped to, so the rank dropped from is the row just older than it. {@code
     * history} is newest first.
     */
    static Optional<Rank> droppedFrom(List<HistoryEntry> history, Optional<Rank> held) {
        for (int i = 0; i < history.size(); i++) {
            if (history.get(i).change() != RankRepository.Change.DROPPED) {
                continue;
            }
            Optional<Rank> before =
                    i + 1 < history.size() ? history.get(i + 1).rank() : Optional.empty();
            int heldAt = held.map(Rank::ordinal).orElse(-1);
            return before.filter(rank -> rank.ordinal() > heldAt);
        }
        return Optional.empty();
    }

    /**
     * Each rank's estimated date: the plan's when it answers, else the pace. The dates are for
     * display only, so a failure here must never take the Ranks page down: it is logged and every
     * rank shows "reached" if it is held today, else "unknown" (no date).
     */
    Map<Rank, Projection> projections(UUID householdId, RankToday today) {
        try {
            Optional<Map<Rank, Projection>> planned =
                    Optional.ofNullable(dates.getIfAvailable())
                            .flatMap(source -> source.datesFor(householdId, today));
            if (planned.isPresent()) {
                return planned.get();
            }
        } catch (RuntimeException e) {
            logFailure("plan dates", e);
        }
        try {
            return pace.project(
                    householdId,
                    today.facts(),
                    today.result(),
                    today.today(),
                    today.rules().annualGrowth());
        } catch (RuntimeException e) {
            logFailure("rank dates", e);
            Map<Rank, OwnProjection> own = new EnumMap<>(Rank.class);
            for (Rank rank : Rank.values()) {
                own.put(
                        rank,
                        today.result().statuses().get(rank).met()
                                ? OwnProjection.reached()
                                : OwnProjection.unknown());
            }
            // Stacking keeps "reached" for held ranks only; the rest become unknown.
            return RankProjection.stack(own, today.today());
        }
    }

    private static void logFailure(String what, RuntimeException e) {
        // Only the exception type and where it was thrown: a message could carry an amount.
        StackTraceElement[] trace = e.getStackTrace();
        log.warn(
                "Could not estimate {} ({} at {}); falling back",
                what,
                e.getClass().getSimpleName(),
                trace.length > 0 ? trace[0] : "unknown");
    }

    /**
     * The household's shared accounts by id, for naming the ones the warning says to reconnect. A
     * private account is never among them, so the warning never names one.
     */
    private static Map<UUID, AtRiskAccountView> accountViews(RankFactsService.Context context) {
        Map<UUID, AtRiskAccountView> views = new HashMap<>();
        for (Account account : context.accounts()) {
            views.put(
                    account.id(),
                    new AtRiskAccountView(
                            account.id(),
                            account.name(),
                            account.institutionName(),
                            account.connectionId()));
        }
        return views;
    }

    /**
     * The page from what was read. Pure, so every state can be tested without a database.
     *
     * @param state the stored rank; empty until the first real rank
     * @param days the evaluated days, newest first, at most the rules' lookback
     * @param countable how many of the newest days each rank's countdown may read (see {@link
     *     RankBuffer#countable})
     * @param history the stored changes, newest first
     * @param today each rank's outcome and progress from today's numbers
     * @param projections each rank's estimated date, from {@link RankPaceService}
     * @param accounts the user's accounts by id, to name the stale ones in the warning
     */
    static RanksResponse response(
            Optional<State> state,
            List<Day> days,
            Map<Rank, Integer> countable,
            List<HistoryEntry> history,
            RankResult today,
            Map<Rank, Projection> projections,
            RankRules rules,
            String currency,
            Map<UUID, AtRiskAccountView> accounts) {
        Optional<Rank> held = state.flatMap(State::rank);
        // -1 while unranked, so Iron is the rank in progress.
        int heldAt = held.map(Rank::ordinal).orElse(-1);

        AtRiskView atRisk =
                RankBuffer.atRisk(held, days, rules, countable)
                        .map(risk -> atRisk(risk, today, accounts))
                        .orElse(null);

        // While at risk, the lowest rank today's numbers don't meet: the one the others go with.
        Rank slipped =
                atRisk == null
                        ? null
                        : Arrays.stream(Rank.values())
                                .filter(rank -> !today.statuses().get(rank).met())
                                .findFirst()
                                .orElse(null);

        List<RankView> ladder = new ArrayList<>();
        for (Rank rank : Rank.values()) {
            Status status = today.statuses().get(rank);
            Projection projection = projections.get(rank);
            ladder.add(
                    new RankView(
                            rank.key(),
                            rules.name(rank),
                            state(rank.ordinal() - heldAt),
                            params(rank, status, rules),
                            progress(status.progress(), status.met()),
                            status.lockedReason(),
                            status.hint(),
                            status.hintAccountId(),
                            rules.graceDays(rank),
                            projection.outcome().name().toLowerCase(Locale.ROOT),
                            projection.projectedOn(),
                            unlocksWith(rank, heldAt, projection, slipped)));
        }

        // Never alongside atRisk: paused() is empty whenever something is at risk.
        PausedView paused =
                RankBuffer.paused(held, days, rules, countable)
                        .map(
                                p ->
                                        new PausedView(
                                                p.rank().key(),
                                                p.causeRank().key(),
                                                p.daysLeft(),
                                                p.clearIn()))
                        .orElse(null);

        return new RanksResponse(
                held.map(Rank::key).orElse(null),
                // The day the held rank began; with no rank there is nothing it describes.
                held.isPresent() ? state.orElseThrow().since() : null,
                currency,
                rules.annualGrowth().toPlainString(),
                atRisk,
                paused,
                ladder,
                history.stream().map(RankService::historyEntry).toList());
    }

    /**
     * The key of the lower rank a met one waits for, or null. A held rank waits on nothing unless
     * it is at risk; then it goes with the lowest rank that {@code slipped}, so that is the one
     * named.
     */
    private static String unlocksWith(Rank rank, int heldAt, Projection projection, Rank slipped) {
        if (projection.unlocksWith() == null) {
            return null;
        }
        if (rank.ordinal() > heldAt) {
            return projection.unlocksWith().key();
        }
        return slipped == null ? null : slipped.key();
    }

    /** {@code stepsAbove} is how far a rank sits above the held one; zero or less is held. */
    private static String state(int stepsAbove) {
        if (stepsAbove <= 0) {
            return "reached";
        }
        return switch (stepsAbove) {
            case 1 -> "in_progress";
            case 2 -> "next";
            default -> "locked";
        };
    }

    /**
     * The definition's numbers, plus the computed target for the ranks whose target depends on the
     * user's spending (Gold, and Diamond to Legend), once that spending is known.
     */
    private static Map<String, String> params(Rank rank, Status status, RankRules rules) {
        // A LinkedHashMap keeps insertion order, like a plain JS object does.
        Map<String, String> params = new LinkedHashMap<>(rules.params(rank));
        if ((rank == Rank.GOLD || RankRules.SCALED_TO_SPENDING.contains(rank))
                && status.progress() instanceof Target target) {
            params.put("target", money(target.target()));
        }
        return params;
    }

    /**
     * The warning. The cause is the rule whose countdown runs out first (see {@link
     * RankBuffer#atRisk}). The amount shown is what keeps the rank at risk: the progress of the
     * highest unmet rank on the cause's measure, since every rank from the cause up to it must be
     * met. Where that rank's progress is unknown (no spending history yet), the cause's own is
     * shown. The reason is always the cause's.
     */
    private static AtRiskView atRisk(
            AtRisk risk, RankResult today, Map<UUID, AtRiskAccountView> accounts) {
        Rank cause = risk.causeRank();
        Status causeStatus = today.statuses().get(cause);
        RiskMeasure measure = RiskMeasure.of(cause, causeStatus);
        Progress shown = causeStatus.progress();
        boolean shownMet = causeStatus.met();
        for (Rank rank : Rank.values()) {
            if (rank.compareTo(risk.rank()) > 0) {
                break;
            }
            Status status = today.statuses().get(rank);
            if (!status.met()
                    && RiskMeasure.of(rank, status) == measure
                    && !(status.progress() instanceof None)) {
                shown = status.progress();
                shownMet = false;
            }
        }
        return new AtRiskView(
                risk.rank().key(),
                risk.daysLeft(),
                cause.key(),
                progress(shown, shownMet),
                causeStatus.lockedReason(),
                accountsToReconnect(causeStatus, accounts));
    }

    /** The stale accounts, only when reconnecting them is the fix; otherwise none. */
    private static List<AtRiskAccountView> accountsToReconnect(
            Status causeStatus, Map<UUID, AtRiskAccountView> accounts) {
        if (!RankEvaluator.RECONNECT_ACCOUNT.equals(causeStatus.lockedReason())) {
            return List.of();
        }
        return causeStatus.staleAccountIds().stream()
                .map(accounts::get)
                .filter(Objects::nonNull)
                .toList();
    }

    private static RankHistoryEntry historyEntry(HistoryEntry entry) {
        return new RankHistoryEntry(
                entry.date(),
                entry.rank().map(Rank::key).orElse(null),
                entry.change().name().toLowerCase(Locale.ROOT),
                entry.comeback());
    }

    // A switch over a sealed interface must cover every type, like an exhaustive switch over a
    // TypeScript union: adding a new kind of Progress stops this compiling until it is handled.
    private static ProgressView progress(Progress progress, boolean met) {
        return switch (progress) {
            case Target target -> target(target, met);
            case Remaining remaining -> remaining(remaining);
            case None none -> new ProgressView("none", null, null, null, null, null);
        };
    }

    private static ProgressView target(Target target, boolean met) {
        return new ProgressView(
                "target",
                money(target.current()),
                money(target.target()),
                percent(target, met),
                null,
                null);
    }

    private static ProgressView remaining(Remaining remaining) {
        return new ProgressView(
                "remaining", null, null, null, remaining.count(), money(remaining.amount()));
    }

    /**
     * How far along, as a whole number from 0 to 100, rounded down so 99.9% never reads as done. A
     * target of zero can't be divided by: it is 100 when the rule is met and 0 when it isn't.
     */
    private static int percent(Target target, boolean met) {
        if (target.target().signum() <= 0) {
            return met ? 100 : 0;
        }
        BigDecimal percent =
                target.current().multiply(HUNDRED).divide(target.target(), 0, RoundingMode.FLOOR);
        // A negative net worth is 0%, and anything past the target is 100%.
        return percent.max(BigDecimal.ZERO).min(HUNDRED).intValueExact();
    }

    private static String money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
