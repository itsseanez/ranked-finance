package com.rankedfinance.ranks;

import java.util.List;
import java.util.Optional;

/**
 * Turns the stored daily qualifying ranks into the rank you actually hold. Pure: the held rank, the
 * days, and the rules go in; a rank comes out. No clock, no database, and every day count comes
 * from {@link RankRules}.
 */
public final class RankBuffer {

    /** A held rank that is on its way to being lost, and how many days are left to recover. */
    public record AtRisk(Rank rank, int daysBelow, int daysLeft) {}

    private RankBuffer() {}

    /**
     * The rank held after reading {@code days}: the stored qualifying ranks, newest first, one per
     * calendar day with no gaps. A day with no rank ({@code Optional.empty()}) is below Iron.
     */
    public static Optional<Rank> next(
            Optional<Rank> held, List<Optional<Rank>> days, RankRules rules) {
        if (days.isEmpty()) {
            return held;
        }
        if (held.isEmpty()) {
            // The very first rank is instant: whatever the newest day qualifies for.
            return days.getFirst();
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
     * below it, with fewer of them than its drop days. A rank that drops at once is never at risk.
     */
    public static Optional<AtRisk> atRisk(
            Optional<Rank> held, List<Optional<Rank>> days, RankRules rules) {
        if (held.isEmpty()) {
            return Optional.empty();
        }
        for (Optional<Rank> rank = held; rank.isPresent(); rank = rank.get().below()) {
            int dropDays = rules.dropDays(rank.get());
            int daysBelow = newestDaysBelow(rank.get(), days);
            if (daysBelow >= 1 && daysBelow < dropDays) {
                return Optional.of(new AtRisk(rank.get(), daysBelow, dropDays - daysBelow));
            }
        }
        return Optional.empty();
    }

    /** A held rank is lost only after a full run of days below it; 0 drop days means at once. */
    private static boolean kept(Rank rank, List<Optional<Rank>> days, RankRules rules) {
        int daysBelow = newestDaysBelow(rank, days);
        return daysBelow < Math.max(1, rules.dropDays(rank));
    }

    /** A rank above yours is earned by a full run of days at or above it. */
    private static boolean earned(Rank rank, List<Optional<Rank>> days, RankRules rules) {
        int earnDays = rules.earnDays(rank);
        if (days.size() < earnDays) {
            return false;
        }
        return days.subList(0, earnDays).stream().noneMatch(day -> below(day, rank));
    }

    /** How many days in a row, counting back from the newest, qualified for less than this rank. */
    private static int newestDaysBelow(Rank rank, List<Optional<Rank>> days) {
        int count = 0;
        while (count < days.size() && below(days.get(count), rank)) {
            count++;
        }
        return count;
    }

    private static boolean below(Optional<Rank> day, Rank rank) {
        return day.isEmpty() || day.get().compareTo(rank) < 0;
    }
}
