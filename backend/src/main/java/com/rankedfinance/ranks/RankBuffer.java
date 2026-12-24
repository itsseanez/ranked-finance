package com.rankedfinance.ranks;

import java.time.LocalDate;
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
 * today. A held rank is lost when one of the rules up to it is not met today and has reached {@code
 * graceDays} days of not being met (failed or unverified). A met day pauses that count rather than
 * resetting it; only {@code clearDays} met days in a row clear it (design: "The rank-loophole
 * fix"). Days the app missed are never in the list, so they neither count nor cancel a countdown.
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

    /**
     * A held rank whose rule is met today but still has a paused countdown: {@code daysLeft} days
     * of failing would lose it, and {@code clearIn} more met days in a row clear the countdown.
     */
    public record Paused(Rank rank, Rank causeRank, int daysLeft, int clearIn) {}

    private RankBuffer() {}

    /** Every rank may count all {@code days}: for callers that don't track when a rank began. */
    public static Map<Rank, Integer> allDays(List<Day> days) {
        Map<Rank, Integer> all = new EnumMap<>(Rank.class);
        for (Rank rank : Rank.values()) {
            all.put(rank, days.size());
        }
        return all;
    }

    /**
     * For each rank in {@code firstHeld}, how many of the dates (newest first) fall on or after the
     * day it was first held. Days before that never count against the rank, so reaching a rank for
     * the first time starts with the full grace. A rank not in the map counts 0.
     */
    public static Map<Rank, Integer> countable(
            List<LocalDate> datesNewestFirst, Map<Rank, LocalDate> firstHeld) {
        Map<Rank, Integer> countable = new EnumMap<>(Rank.class);
        firstHeld.forEach(
                (rank, since) -> {
                    int count = 0;
                    // Newest first, so stop at the first date before the rank began.
                    while (count < datesNewestFirst.size()
                            && !datesNewestFirst.get(count).isBefore(since)) {
                        count++;
                    }
                    countable.put(rank, count);
                });
        return countable;
    }

    /**
     * The rank held after reading {@code days}: the evaluated days, newest first, never a skipped
     * day. With no rank held yet, the rank is whatever today meets, at once. {@code countable} is
     * how many of the newest days each rank's countdown may read (see {@link #countable}).
     */
    public static Optional<Rank> next(
            Optional<Rank> held, List<Day> days, RankRules rules, Map<Rank, Integer> countable) {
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
            // Met today keeps the rank even with a spent count: only a failing day finishes it.
            if (rank.compareTo(held.get()) > 0
                    || (!today.met(rank)
                            && countdown(rank, days, rules, countableFor(countable, rank))
                                    >= rules.graceDays(rank))) {
                break;
            }
            kept = Optional.of(rank);
        }
        if (kept.equals(held) && allMetUpTo(today, held.get())) {
            // Nothing up to the held rank is failing today, so climb while each next rule is met.
            return metPrefix(today, held);
        }
        return kept;
    }

    /**
     * How many days this rule has failed (or been unverified) in the countdown, reading newest
     * first up to {@code countable} days. A met run shorter than the rank's {@code clearDays} only
     * pauses the count, which resumes on the next failing day; a run of {@code clearDays} clears
     * it, and nothing older is read.
     */
    public static int countdown(Rank rank, List<Day> days, RankRules rules, int countable) {
        int count = 0;
        int i = 0;
        int limit = Math.min(days.size(), countable);
        while (i < limit) {
            if (!days.get(i).met(rank)) {
                count++;
                i++;
                continue;
            }
            int run = 0;
            while (i < limit && days.get(i).met(rank)) {
                run++;
                i++;
            }
            if (run >= rules.clearDays(rank)) {
                break;
            }
        }
        return count;
    }

    /**
     * The held rank's warning, when any rule at or below it is failing today with a countdown: the
     * one with the fewest days left, the lowest rank on a tie. A rule already at or past its grace
     * is skipped.
     */
    public static Optional<AtRisk> atRisk(
            Optional<Rank> held, List<Day> days, RankRules rules, Map<Rank, Integer> countable) {
        if (held.isEmpty() || days.isEmpty()) {
            return Optional.empty();
        }
        Optional<AtRisk> soonest = Optional.empty();
        for (Rank rank : Rank.values()) {
            if (rank.compareTo(held.get()) > 0) {
                break;
            }
            if (days.getFirst().met(rank)) {
                continue;
            }
            int countdown = countdown(rank, days, rules, countableFor(countable, rank));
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
     * The quiet counterpart of {@link #atRisk}: a rule at or below the held rank is met today but
     * its countdown is paused above 0. The fewest days left wins, the lowest rank on a tie. Empty
     * when something is at risk (the warning wins) or nothing is paused.
     */
    public static Optional<Paused> paused(
            Optional<Rank> held, List<Day> days, RankRules rules, Map<Rank, Integer> countable) {
        if (held.isEmpty() || days.isEmpty() || atRisk(held, days, rules, countable).isPresent()) {
            return Optional.empty();
        }
        Optional<Paused> soonest = Optional.empty();
        for (Rank rank : Rank.values()) {
            if (rank.compareTo(held.get()) > 0) {
                break;
            }
            if (!days.getFirst().met(rank)) {
                continue;
            }
            int limit = countableFor(countable, rank);
            int countdown = countdown(rank, days, rules, limit);
            if (countdown < 1) {
                continue;
            }
            // A spent count (kept only because today is met) shows 0 days left.
            int daysLeft = Math.max(0, rules.graceDays(rank) - countdown);
            if (soonest.isEmpty() || daysLeft < soonest.get().daysLeft()) {
                int run = 0;
                while (run < Math.min(days.size(), limit) && days.get(run).met(rank)) {
                    run++;
                }
                int clearIn = rules.clearDays(rank) - run;
                soonest = Optional.of(new Paused(held.get(), rank, daysLeft, clearIn));
            }
        }
        return soonest;
    }

    /** A rank missing from the map has no countable days. */
    private static int countableFor(Map<Rank, Integer> countable, Rank rank) {
        return countable.getOrDefault(rank, 0);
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
