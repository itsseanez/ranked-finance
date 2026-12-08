package com.rankedfinance.ranks;

import com.rankedfinance.ranks.RankBuffer.AtRisk;
import com.rankedfinance.ranks.RankBuffer.Day;
import com.rankedfinance.ranks.RankRepository.HistoryEntry;
import com.rankedfinance.ranks.RankRepository.State;
import com.rankedfinance.ranks.RankResult.None;
import com.rankedfinance.ranks.RankResult.Parts;
import com.rankedfinance.ranks.RankResult.Progress;
import com.rankedfinance.ranks.RankResult.Remaining;
import com.rankedfinance.ranks.RankResult.Status;
import com.rankedfinance.ranks.RankResult.Target;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Builds the Ranks page. The rank held, the "at risk" warning, and the history come from the stored
 * rows that {@link RankDaily} wrote; each rank's progress comes from today's numbers. It only
 * reads: it never stores a day, changes the rank, or replays history.
 */
@Service
public class RankService {

    private static final int HISTORY_LIMIT = 50;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final RankRepository ranks;
    private final RankFactsService facts;
    private final UserRepository users;
    private final Clock clock;

    public RankService(
            RankRepository ranks, RankFactsService facts, UserRepository users, Clock clock) {
        this.ranks = ranks;
        this.facts = facts;
        this.users = users;
        this.clock = clock;
    }

    public RanksResponse ranks(UUID userId) {
        // "Today" is the owner's date, not the server's.
        LocalDate today = LocalDate.now(clock.withZone(users.timeZone(userId)));
        RankFactsService.Context context = facts.context(userId, today, today, today);
        RankRules rules = context.rules();
        RankResult result = RankEvaluator.evaluate(facts.factsFor(context, today), rules);
        return response(
                ranks.state(userId),
                ranks.lastDays(userId, rules.longestBuffer()),
                ranks.history(userId, HISTORY_LIMIT),
                result,
                rules,
                context.homeCurrency());
    }

    /**
     * The page from what was read. Pure, so every state can be tested without a database.
     *
     * @param state the stored rank; empty until the first real rank
     * @param days the stored days, newest first, at most the rules' longest buffer
     * @param history the stored changes, newest first
     * @param today what today's numbers qualify for, with each rank's progress
     */
    static RanksResponse response(
            Optional<State> state,
            List<Day> days,
            List<HistoryEntry> history,
            RankResult today,
            RankRules rules,
            String currency) {
        Optional<Rank> held = state.flatMap(State::rank);
        // -1 while unranked, so Iron is the rank in progress.
        int heldAt = held.map(Rank::ordinal).orElse(-1);

        List<RankView> ladder = new ArrayList<>();
        for (Rank rank : Rank.values()) {
            Status status = today.statuses().get(rank);
            ladder.add(
                    new RankView(
                            rank.key(),
                            rules.name(rank),
                            state(rank.ordinal() - heldAt),
                            params(rank, status, rules),
                            progress(status.progress(), status.met()),
                            status.lockedReason(),
                            rules.earnDays(rank),
                            rules.dropDays(rank),
                            earningDays(rank, state, days, today, rules)));
        }

        AtRiskView atRisk =
                RankBuffer.atRisk(held, days, rules).map(risk -> atRisk(risk, today)).orElse(null);

        return new RanksResponse(
                held.map(Rank::key).orElse(null),
                // The day the held rank began; with no rank there is nothing it describes.
                held.isPresent() ? state.orElseThrow().since() : null,
                currency,
                atRisk,
                ladder,
                history.stream().map(RankService::historyEntry).toList());
    }

    /**
     * How many days into earning a rank the user is: the newest run of stored days at or above it,
     * never more than its earn days. Null unless the rank is above the held one and today's numbers
     * qualify for it (every rank below included), and null while today isn't stored yet.
     */
    private static Integer earningDays(
            Rank rank, Optional<State> state, List<Day> days, RankResult today, RankRules rules) {
        if (state.isEmpty()) {
            // Never ranked: the first rank is instant, so there is nothing to count toward.
            return null;
        }
        Optional<Rank> held = state.get().rank();
        boolean aboveHeld = held.isEmpty() || rank.compareTo(held.get()) > 0;
        boolean metToday =
                today.qualifying().isPresent() && today.qualifying().get().compareTo(rank) >= 0;
        if (!aboveHeld || !metToday) {
            return null;
        }
        int run = 0;
        while (run < days.size()
                && days.get(run).qualifying().isPresent()
                && days.get(run).qualifying().get().compareTo(rank) >= 0) {
            run++;
        }
        return run == 0 ? null : Math.min(run, rules.earnDays(rank));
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
     * The definition's numbers, plus the computed target for the two ranks whose target depends on
     * the user's spending (Gold and Legend), once that spending is known.
     */
    private static Map<String, String> params(Rank rank, Status status, RankRules rules) {
        // A LinkedHashMap keeps insertion order, like a plain JS object does.
        Map<String, String> params = new LinkedHashMap<>(rules.params(rank));
        if ((rank == Rank.GOLD || rank == Rank.LEGEND)
                && status.progress() instanceof Target target) {
            params.put("target", money(target.target()));
        }
        return params;
    }

    /**
     * The warning. {@code causeRank} is the lowest rank at or below the one at risk that today's
     * numbers don't meet (the rank at risk itself when they all are met). The amount shown is what
     * keeps the rank at risk: the progress of the highest unmet rank on the cause's measure, since
     * every rank from the cause up to it must be met. Where that rank's progress is unknown (no
     * spending history yet), the cause's own is shown. The reason is always the cause's.
     */
    private static AtRiskView atRisk(AtRisk risk, RankResult today) {
        Rank cause = risk.rank();
        for (Rank rank : Rank.values()) {
            if (rank.compareTo(risk.rank()) > 0) {
                break;
            }
            if (!today.statuses().get(rank).met()) {
                cause = rank;
                break;
            }
        }
        Status causeStatus = today.statuses().get(cause);
        RiskMeasure measure = RiskMeasure.of(cause, causeStatus);
        Progress shown = measure.progressOf(causeStatus);
        boolean shownMet = causeStatus.met();
        for (Rank rank : Rank.values()) {
            if (rank.compareTo(risk.rank()) > 0) {
                break;
            }
            Status status = today.statuses().get(rank);
            if (!status.met()
                    && RiskMeasure.of(rank, status) == measure
                    && !(measure.progressOf(status) instanceof None)) {
                shown = measure.progressOf(status);
                shownMet = false;
            }
        }
        return new AtRiskView(
                risk.rank().key(),
                risk.daysLeft(),
                cause.key(),
                progress(shown, shownMet),
                causeStatus.lockedReason());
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
            case Parts parts ->
                    new ProgressView(
                            "parts",
                            null,
                            null,
                            null,
                            null,
                            null,
                            remaining(parts.debt()),
                            // The invested target is zero only when there is no income, and then
                            // that part is not met however much was invested.
                            target(parts.invested(), parts.invested().target().signum() > 0));
            case None none -> new ProgressView("none", null, null, null, null, null, null, null);
        };
    }

    private static ProgressView target(Target target, boolean met) {
        return new ProgressView(
                "target",
                money(target.current()),
                money(target.target()),
                percent(target, met),
                null,
                null,
                null,
                null);
    }

    private static ProgressView remaining(Remaining remaining) {
        return new ProgressView(
                "remaining",
                null,
                null,
                null,
                remaining.count(),
                money(remaining.amount()),
                null,
                null);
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
