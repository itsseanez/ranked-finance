package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.ranks.RankBuffer.AtRisk;
import com.rankedfinance.ranks.RankBuffer.Day;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Things that must hold for any held rank and any run of evaluated days. Days come in streaks, so
 * climbs, drops, and countdowns really happen. Each streak has a level (every rule up to it met),
 * and some streaks also have a hole: one lower rule failed or unverified while the rules above it
 * are met, the way an emergency fund dips under a Diamond holder. Every case is checked under the
 * shipped grace days (14, and 30 for Legend) and under two short sets where countdowns finish far
 * more often: 3 for every rank, and 2 to 4 depending on the rank. The seed is fixed, so a failure
 * repeats; the failing case is printed in the assertion message.
 */
class RankBufferInvariantsTest {

    private static final long SEED = 20261209L;
    private static final int CASES = 5_000;
    private static final int LONGEST = 60;
    private static final int NO_RANK = -1;
    private static final Outcome[] NOT_MET = {Outcome.FAILED, Outcome.UNVERIFIED};
    private static final List<RankRules> RULE_SETS =
            List.of(
                    TestRankRules.shipped(),
                    TestRankRules.withGraceDays(rank -> 3),
                    TestRankRules.withGraceDays(rank -> 2 + rank.ordinal() % 3));

    /** One generated input: the rank held before, and the evaluated days, newest first. */
    private record Case(Optional<Rank> held, List<Day> days) {}

    private static List<Case> cases;

    @BeforeAll
    static void generate() {
        Random random = new Random(SEED);
        cases = new ArrayList<>();
        for (int i = 0; i < CASES; i++) {
            List<Day> days = days(random);
            cases.add(new Case(held(random, days), days));
        }
    }

    @Test
    void theGeneratorReachesClimbsDropsAndRisk() {
        for (RankRules rules : RULE_SETS) {
            int rose = 0;
            int fell = 0;
            int stayed = 0;
            int first = 0;
            int atRisk = 0;
            for (Case c : cases) {
                Optional<Rank> result =
                        RankBuffer.next(c.held(), c.days(), rules, TestDays.allDays(c.days()));
                int before = level(c.held());
                int after = level(result);
                if (c.held().isEmpty()) {
                    first++;
                } else if (after > before) {
                    rose++;
                } else if (after < before) {
                    fell++;
                } else {
                    stayed++;
                }
                if (RankBuffer.atRisk(result, c.days(), rules, TestDays.allDays(c.days()))
                        .isPresent()) {
                    atRisk++;
                }
            }
            assertThat(List.of(rose, fell, stayed, first, atRisk))
                    .as("rose, fell, stayed, first, at risk")
                    .allMatch(count -> count > 100);
        }
        assertThat(cases).anyMatch(c -> c.days().isEmpty());
        assertThat(cases).anyMatch(c -> c.days().size() == LONGEST);
    }

    @Test
    void theRankNeverRisesAboveTodaysMetPrefixUnlessItWasHeld() {
        forEveryCase(
                (c, rules, result) -> {
                    if (c.days().isEmpty()) {
                        return;
                    }
                    int bound = Math.max(level(c.held()), metPrefix(c.days().getFirst()));
                    assertThat(level(result)).as("%s", c).isLessThanOrEqualTo(bound);
                    if (level(result) > level(c.held())) {
                        assertThat(level(result))
                                .as("%s", c)
                                .isEqualTo(metPrefix(c.days().getFirst()));
                    }
                });
    }

    @Test
    void noRankIsLostBeforeItsGraceDays() {
        forEveryCase(
                (c, rules, result) -> {
                    if (level(result) >= level(c.held())) {
                        return;
                    }
                    // The rank just above the result is the one that broke the stack.
                    Rank lost = Rank.values()[level(result) + 1];
                    // Pause, not reset (spec "The rank-loophole fix"): a rank is lost only when
                    // today's rule isn't met and the (paused) count has reached its grace.
                    assertThat(c.days().getFirst().met(lost)).as("%s", c).isFalse();
                    assertThat(RankBuffer.countdown(lost, c.days(), rules, c.days().size()))
                            .as("%s", c)
                            .isGreaterThanOrEqualTo(rules.graceDays(lost));
                    for (Rank rank : Rank.values()) {
                        // A rule met today is kept even with a spent paused count.
                        if (rank.ordinal() <= level(result) && !c.days().getFirst().met(rank)) {
                            assertThat(RankBuffer.countdown(rank, c.days(), rules, c.days().size()))
                                    .as("%s %s", rank, c)
                                    .isLessThan(rules.graceDays(rank));
                        }
                    }
                });
    }

    @Test
    void removingAMetDayFromTheMiddleNeverRaisesTheRank() {
        forEveryCase(
                (c, rules, result) -> {
                    // A day with every rule met; today (index 0) is not the middle.
                    for (int i = 1; i < c.days().size(); i++) {
                        if (metPrefix(c.days().get(i)) == Rank.LEGEND.ordinal()) {
                            List<Day> without = new ArrayList<>(c.days());
                            without.remove(i);
                            assertThat(
                                            level(
                                                    RankBuffer.next(
                                                            c.held(),
                                                            without,
                                                            rules,
                                                            TestDays.allDays(without))))
                                    .as("without day %d of %s", i, c)
                                    .isLessThanOrEqualTo(level(result));
                        }
                    }
                });
    }

    @Test
    void theFirstRankIsTodaysMetPrefix() {
        forEveryCase(
                (c, rules, result) -> {
                    if (c.held().isEmpty() && !c.days().isEmpty()) {
                        assertThat(level(result))
                                .as("%s", c)
                                .isEqualTo(metPrefix(c.days().getFirst()));
                    }
                });
    }

    @Test
    void noDaysChangesNothing() {
        forEveryCase(
                (c, rules, result) -> {
                    if (c.days().isEmpty()) {
                        assertThat(result).as("%s", c).isEqualTo(c.held());
                    }
                });
    }

    @Test
    void feedingTheResultBackInChangesNothing() {
        forEveryCase(
                (c, rules, result) ->
                        assertThat(
                                        RankBuffer.next(
                                                result,
                                                c.days(),
                                                rules,
                                                TestDays.allDays(c.days())))
                                .as("%s", c)
                                .isEqualTo(result));
    }

    @Test
    void atRiskIsTheSoonestCountdownAtOrBelowTheHeldRank() {
        forEveryCase(
                (c, rules, result) -> {
                    Optional<AtRisk> atRisk =
                            RankBuffer.atRisk(result, c.days(), rules, TestDays.allDays(c.days()));
                    boolean anyCounting = false;
                    int fewestLeft = Integer.MAX_VALUE;
                    for (Rank rank : Rank.values()) {
                        int countdown =
                                RankBuffer.countdown(rank, c.days(), rules, c.days().size());
                        // Only rules not met today warn; a met rule with a paused count is
                        // reported by paused() instead (spec "The rank-loophole fix").
                        boolean unmetToday = !c.days().isEmpty() && !c.days().getFirst().met(rank);
                        if (rank.ordinal() <= level(result) && unmetToday && countdown >= 1) {
                            anyCounting = true;
                            fewestLeft = Math.min(fewestLeft, rules.graceDays(rank) - countdown);
                        }
                    }
                    assertThat(atRisk.isPresent()).as("%s", c).isEqualTo(anyCounting);
                    if (atRisk.isEmpty()) {
                        return;
                    }
                    AtRisk risk = atRisk.get();
                    assertThat(Optional.of(risk.rank())).as("%s", c).isEqualTo(result);
                    assertThat(risk.causeRank()).as("%s", c).isLessThanOrEqualTo(risk.rank());
                    assertThat(risk.daysLeft()).as("%s", c).isPositive().isEqualTo(fewestLeft);
                    assertThat(risk.daysLeft())
                            .as("%s", c)
                            .isEqualTo(
                                    rules.graceDays(risk.causeRank())
                                            - RankBuffer.countdown(
                                                    risk.causeRank(),
                                                    c.days(),
                                                    rules,
                                                    c.days().size()));
                });
    }

    @Test
    void pausedAppearsOnlyWhenNothingIsAtRiskAndAMetRuleStillCounts() {
        // Counted per rule set, so the checks below are shown to run, not skipped every time.
        Map<RankRules, Integer> reached = new java.util.HashMap<>();
        forEveryCase(
                (c, rules, result) -> {
                    var all = TestDays.allDays(c.days());
                    var paused = RankBuffer.paused(result, c.days(), rules, all);
                    if (RankBuffer.atRisk(result, c.days(), rules, all).isPresent()
                            || result.isEmpty()
                            || c.days().isEmpty()) {
                        assertThat(paused).as("%s", c).isEmpty();
                        return;
                    }
                    if (paused.isEmpty()) {
                        return;
                    }
                    reached.merge(rules, 1, Integer::sum);
                    var p = paused.get();
                    assertThat(c.days().getFirst().met(p.causeRank())).as("%s", c).isTrue();
                    assertThat(p.causeRank()).as("%s", c).isLessThanOrEqualTo(p.rank());
                    assertThat(p.daysLeft()).as("%s", c).isNotNegative();
                    assertThat(p.clearIn()).as("%s", c).isPositive();
                });
        for (RankRules rules : RULE_SETS) {
            assertThat(reached.getOrDefault(rules, 0)).as("paused cases").isGreaterThan(100);
        }
    }

    /** Like a JS callback {@code (c, rules, result) => void}; Java needs the shape declared. */
    @FunctionalInterface
    private interface Check {
        void check(Case c, RankRules rules, Optional<Rank> result);
    }

    private static void forEveryCase(Check check) {
        for (RankRules rules : RULE_SETS) {
            for (Case c : cases) {
                check.check(
                        c,
                        rules,
                        RankBuffer.next(c.held(), c.days(), rules, TestDays.allDays(c.days())));
            }
        }
    }

    private static int level(Optional<Rank> rank) {
        return rank.map(Rank::ordinal).orElse(NO_RANK);
    }

    /** The highest rank met today along with every rank below it; -1 when Iron isn't. */
    private static int metPrefix(Day day) {
        int level = NO_RANK;
        for (Rank rank : Rank.values()) {
            if (day.outcomes().get(rank) != Outcome.MET) {
                break;
            }
            level = rank.ordinal();
        }
        return level;
    }

    private static Optional<Rank> rank(int level) {
        return level == NO_RANK ? Optional.empty() : Optional.of(Rank.values()[level]);
    }

    /**
     * 0 to 60 days in streaks of 1 to 20; each streak's level is usually a step or two from the
     * last. Every rule up to the level is met and the next one isn't; rules above that are random.
     * One streak in four has a hole: a rule at or below the level that isn't met.
     */
    private static List<Day> days(Random random) {
        int length = random.nextInt(LONGEST + 1);
        int top = Rank.values().length - 1;
        int level = random.nextInt(NO_RANK, top + 1);
        List<Day> days = new ArrayList<>();
        while (days.size() < length) {
            int streak = 1 + random.nextInt(20);
            Map<Rank, Outcome> outcomes = new EnumMap<>(Rank.class);
            for (Rank rank : Rank.values()) {
                Outcome outcome;
                if (rank.ordinal() <= level) {
                    outcome = Outcome.MET;
                } else if (rank.ordinal() == level + 1) {
                    outcome = NOT_MET[random.nextInt(2)];
                } else {
                    outcome = Outcome.values()[random.nextInt(Outcome.values().length)];
                }
                outcomes.put(rank, outcome);
            }
            if (level >= 0 && random.nextInt(4) == 0) {
                outcomes.put(Rank.values()[random.nextInt(level + 1)], NOT_MET[random.nextInt(2)]);
            }
            Day day = new Day(outcomes);
            for (int i = 0; i < streak && days.size() < length; i++) {
                days.add(day);
            }
            level =
                    random.nextInt(4) == 0
                            ? random.nextInt(NO_RANK, top + 1)
                            : Math.clamp(level + random.nextInt(-2, 3), NO_RANK, top);
        }
        return days;
    }

    /**
     * No rank one time in six; otherwise near one of the days' levels, so the streaks bear on it.
     */
    private static Optional<Rank> held(Random random, List<Day> days) {
        if (random.nextInt(6) == 0) {
            return Optional.empty();
        }
        int top = Rank.values().length - 1;
        if (days.isEmpty() || random.nextInt(4) == 0) {
            return rank(random.nextInt(0, top + 1));
        }
        int near = metPrefix(days.get(random.nextInt(days.size())));
        return rank(Math.clamp(near + random.nextInt(-2, 3), 0, top));
    }
}
