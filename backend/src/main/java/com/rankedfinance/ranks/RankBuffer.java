package com.rankedfinance.ranks;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Turns the stored daily outcomes into the rank you actually hold. Pure: the held rank, the days,
 * and the rules go in; a rank comes out. No clock, no database, and every day count comes from
 * {@link RankRules}.
 *
 * <p>Promotion is immediate: a rank is held as soon as its rule and every rule below it are met
 * today. A held rank is lost only when one of the rules up to it has gone {@code graceDays} days in
 * a row without being met (failed or unverified), counted back to the newest day it was met. Days
 * the app missed are never in the list, so they neither count nor cancel a countdown.
 */
public final class RankBuffer {

    /** One evaluated day: each rank's own rule, met, failed, or unverified. */
    public record Day(Map<Rank, Outcome> outcomes) {

        public Day {
            // An EnumMap copy keeps the ladder order; unmodifiableMap makes the record read-only.
            // putAll rather than the copy constructor, which refuses an empty plain map.
            Map<Rank, Outcome> copy = new EnumMap<>(Rank.class);
            copy.putAll(outcomes);
            outcomes = Collections.unmodifiableMap(copy);
        }

        /** The day as the evaluator worked it out. */
        public static Day of(RankResult result) {
            Map<Rank, Outcome> outcomes = new EnumMap<>(Rank.class);
            result.statuses().forEach((rank, status) -> outcomes.put(rank, status.outcome()));
            return new Day(outcomes);
        }

        /** A rank missing from the day counts as not met. */
        boolean met(Rank rank) {
            return outcomes.get(rank) == Outcome.MET;
        }
    }

    /**
     * A held rank on its way to being lost: {@code causeRank} is the rule at or below it whose
     * countdown runs out first, with {@code daysLeft} days to meet it again.
     */
    public record AtRisk(Rank rank, Rank causeRank, int daysLeft) {}

    private RankBuffer() {}

    /**
     * The rank held after reading {@code days}: the evaluated days, newest first, never a skipped
     * day. With no rank held yet, the rank is whatever today meets, at once.
     */
    public static Optional<Rank> next(Optional<Rank> held, List<Day> days, RankRules rules) {
        if (days.isEmpty()) {
            return held;
        }
        Day today = days.getFirst();
        if (held.isEmpty()) {
            return metPrefix(today, Optional.empty());
        }
        // Ranks stack, so walk up from Iron and stop at the first held rank whose grace has run
        // out. Rank.values() is the ladder in order, like Object.values() on a JS enum object.
        Optional<Rank> kept = Optional.empty();
        for (Rank rank : Rank.values()) {
            if (rank.compareTo(held.get()) > 0 || countdown(rank, days) >= rules.graceDays(rank)) {
                break;
            }
            kept = Optional.of(rank);
        }
        if (kept.equals(held) && allMetUpTo(today, held.get())) {
            // Nothing up to the held rank is counting down, so climb while each next rule is met.
            return metPrefix(today, held);
        }
        return kept;
    }

    /**
     * How many of the newest days in a row this rank's rule wasn't met (failed or unverified),
     * counting back to the newest day it was met.
     */
    public static int countdown(Rank rank, List<Day> days) {
        int count = 0;
        while (count < days.size() && !days.get(count).met(rank)) {
            count++;
        }
        return count;
    }

    /**
     * The held rank's warning, when any rule at or below it is counting down: the one with the
     * fewest days left, the lowest rank on a tie. A rule already at or past its grace is skipped.
     */
    public static Optional<AtRisk> atRisk(Optional<Rank> held, List<Day> days, RankRules rules) {
        if (held.isEmpty()) {
            return Optional.empty();
        }
        Optional<AtRisk> soonest = Optional.empty();
        for (Rank rank : Rank.values()) {
            if (rank.compareTo(held.get()) > 0) {
                break;
            }
            int countdown = countdown(rank, days);
            if (countdown < 1) {
                continue;
            }
            int daysLeft = rules.graceDays(rank) - countdown;
            if (daysLeft < 1) {
                // Past its grace (lowered in data since the last run): being lost, not at risk.
                continue;
            }
            // Strictly fewer, so the lowest rank wins a tie.
            if (soonest.isEmpty() || daysLeft < soonest.get().daysLeft()) {
                soonest = Optional.of(new AtRisk(held.get(), rank, daysLeft));
            }
        }
        return soonest;
    }

    /**
     * The highest rank met today along with every rank below it, starting the climb above {@code
     * from} (which is taken as met); from empty, the climb starts at Iron.
     */
    private static Optional<Rank> metPrefix(Day today, Optional<Rank> from) {
        Optional<Rank> top = from;
        for (Rank rank : Rank.values()) {
            if (from.isPresent() && rank.compareTo(from.get()) <= 0) {
                continue;
            }
            if (!today.met(rank)) {
                break;
            }
            top = Optional.of(rank);
        }
        return top;
    }

    /** Whether every rule up to and including this rank is met on the day. */
    private static boolean allMetUpTo(Day day, Rank top) {
        for (Rank rank : Rank.values()) {
            if (rank.compareTo(top) > 0) {
                break;
            }
            if (!day.met(rank)) {
                return false;
            }
        }
        return true;
    }
}
