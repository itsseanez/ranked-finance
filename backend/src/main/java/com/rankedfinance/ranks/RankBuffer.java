package com.rankedfinance.ranks;

import java.util.List;
import java.util.Optional;

/**
 * Turns the stored daily qualifying ranks into the rank you actually hold. Pure: the held rank, the
 * days, and the rules go in; a rank comes out. No clock, no database, and every day count comes
 * from {@link RankRules}.
 */
public final class RankBuffer {

    /**
     * One stored day: the rank its numbers qualified for (empty is below Iron), and the rank it
     * missed only for something not yet known, if any (see {@link RankResult#graceRank}).
     */
    public record Day(Optional<Rank> qualifying, Optional<Rank> graceRank) {

        /** A day with nothing in grace. */
        public static Day of(Optional<Rank> qualifying) {
            return new Day(qualifying, Optional.empty());
        }

        boolean below(Rank rank) {
            return qualifying.isEmpty() || qualifying.get().compareTo(rank) < 0;
        }

        /** Below this rank, but only for something not yet known. */
        boolean inGrace(Rank rank) {
            // Optional.filter keeps the value only when the test passes, like a one-item
            // Array.filter.
            return below(rank) && graceRank.filter(rank::equals).isPresent();
        }
    }

    /** A held rank that is on its way to being lost, and how many days are left to recover. */
    public record AtRisk(Rank rank, int daysBelow, int daysLeft) {}

    private RankBuffer() {}

    /**
     * The rank held after reading {@code days}: the stored days, newest first, one per calendar day
     * with no gaps. A day with no rank ({@code Optional.empty()}) is below Iron.
     */
    public static Optional<Rank> next(Optional<Rank> held, List<Day> days, RankRules rules) {
        if (days.isEmpty()) {
            return held;
        }
        if (held.isEmpty()) {
            // The very first rank is instant: whatever the newest day qualifies for.
            return days.getFirst().qualifying();
        }
        // Ranks stack, so walk up from Iron and stop at the first rank that is neither kept nor
        // earned. Rank.values() is the ladder in order, like Object.values() on a JS enum object.
        Optional<Rank> result = Optional.empty();
        for (Rank rank : Rank.values()) {
            boolean alreadyHeld = rank.compareTo(held.get()) <= 0;
            if (!(alreadyHeld ? kept(rank, days, rules) : earned(rank, days, rules))) {
                break;
            }
            result = Optional.of(rank);
        }
        return result;
    }

    /**
     * The highest held rank that has started to slip but can still be saved: its newest days are
     * below it, with fewer of them than the run allows. A rank that drops at once is never at risk,
     * unless its days below are days in grace.
     */
    public static Optional<AtRisk> atRisk(Optional<Rank> held, List<Day> days, RankRules rules) {
        if (held.isEmpty()) {
            return Optional.empty();
        }
        for (Optional<Rank> rank = held; rank.isPresent(); rank = rank.get().below()) {
            int daysBelow = newestDaysBelow(rank.get(), days);
            int allowed = daysAllowed(rank.get(), days, daysBelow, rules);
            if (daysBelow >= 1 && daysBelow < allowed) {
                return Optional.of(new AtRisk(rank.get(), daysBelow, allowed - daysBelow));
            }
        }
        return Optional.empty();
    }

    /** A held rank is lost only after a full run of days below it; 0 days allowed means at once. */
    private static boolean kept(Rank rank, List<Day> days, RankRules rules) {
        int daysBelow = newestDaysBelow(rank, days);
        return daysBelow < Math.max(1, daysAllowed(rank, days, daysBelow, rules));
    }

    /**
     * How long the newest run of days below a rank may get before the rank is lost: the smallest
     * count any day of the run allows. A day in grace allows the rank's grace days; any other day
     * allows its drop days. So one ordinary day below ends a grace run on the ordinary count (at
     * once, for Silver).
     */
    private static int daysAllowed(Rank rank, List<Day> days, int daysBelow, RankRules rules) {
        return days.subList(0, daysBelow).stream()
                .mapToInt(day -> day.inGrace(rank) ? rules.graceDays(rank) : rules.dropDays(rank))
                .min()
                .orElse(rules.dropDays(rank));
    }

    /** A rank above yours is earned by a full run of days at or above it. */
    private static boolean earned(Rank rank, List<Day> days, RankRules rules) {
        int earnDays = rules.earnDays(rank);
        if (days.size() < earnDays) {
            return false;
        }
        return days.subList(0, earnDays).stream().noneMatch(day -> day.below(rank));
    }

    /** How many days in a row, counting back from the newest, qualified for less than this rank. */
    private static int newestDaysBelow(Rank rank, List<Day> days) {
        int count = 0;
        while (count < days.size() && days.get(count).below(rank)) {
            count++;
        }
        return count;
    }
}
