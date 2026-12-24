package com.rankedfinance.ranks;

import com.rankedfinance.ranks.RankBuffer.Day;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Builds evaluated days for buffer tests. A day can be written as a string in ladder order, one
 * letter per rank from Iron up: {@code M} met, {@code F} failed, {@code U} unverified. Ranks past
 * the end of the string are failed, so {@code "MMF"} is Iron and Bronze met and the rest failed.
 */
final class TestDays {
    private TestDays() {}

    static Day day(String outcomes) {
        Map<Rank, Outcome> map = new EnumMap<>(Rank.class);
        for (Rank rank : Rank.values()) {
            char letter =
                    rank.ordinal() < outcomes.length() ? outcomes.charAt(rank.ordinal()) : 'F';
            map.put(
                    rank,
                    switch (letter) {
                        case 'M' -> Outcome.MET;
                        case 'F' -> Outcome.FAILED;
                        case 'U' -> Outcome.UNVERIFIED;
                        default -> throw new IllegalArgumentException("bad outcome " + letter);
                    });
        }
        return new Day(map);
    }

    /** Every rank up to {@code rank} met, the rest failed; null is every rank failed. */
    static Day metUpTo(Rank rank) {
        int top = rank == null ? -1 : rank.ordinal();
        return day("M".repeat(top + 1));
    }

    /** The highest rank met along with every rank below it; empty when Iron isn't. */
    static Optional<Rank> metPrefix(Day day) {
        Optional<Rank> prefix = Optional.empty();
        for (Rank rank : Rank.values()) {
            if (day.outcomes().get(rank) != Outcome.MET) {
                break;
            }
            prefix = Optional.of(rank);
        }
        return prefix;
    }

    /** {@code count} copies of one day. */
    static List<Day> run(Day day, int count) {
        return Collections.nCopies(count, day);
    }

    /** {@code count} days with every rank up to {@code rank} met. */
    static List<Day> run(Rank rank, int count) {
        return run(metUpTo(rank), count);
    }

    /**
     * Every rank may count all {@code days}, as if each was held before the oldest one: for buffer
     * tests that aren't about when a rank began.
     */
    static Map<Rank, Integer> allDays(List<Day> days) {
        Map<Rank, Integer> all = new EnumMap<>(Rank.class);
        for (Rank rank : Rank.values()) {
            all.put(rank, days.size());
        }
        return all;
    }

    /** Runs joined, newest first. */
    @SafeVarargs
    static List<Day> days(List<Day>... runs) {
        List<Day> days = new ArrayList<>();
        for (List<Day> run : runs) {
            days.addAll(run);
        }
        return days;
    }
}
