package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.ranks.RankBuffer.AtRisk;
import com.rankedfinance.ranks.RankBuffer.Day;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Things that must hold for any held rank and any run of days. Days come in streaks, so climbs and
 * drops really happen, and some streaks are "marked": below a rank for a cause with its own count,
 * which is what a day with known high-interest debt is for Silver. Every case is checked under the
 * shipped day counts (earn 14, drop 14, a marked day costs Silver at once) and under three short
 * sets where streaks finish far more often: earn 4 and drop 4, so the window is exactly one streak;
 * earn 3 and drop 5, so the two counts differ; and the same with a marked day costing Silver after
 * 2 days instead of none. The seed is fixed, so a failure repeats; the failing case is printed in
 * the assertion message.
 *
 * <p>"The window" is the newest days the buffer can read: as many as the longest count in the
 * rules. A day with no rank sits below Iron.
 */
class RankBufferInvariantsTest {

    private static final long SEED = 20261206L;
    private static final int CASES = 5_000;
    private static final int LONGEST = 60;
    private static final int NO_RANK = -1;
    private static final List<RankRules> RULE_SETS =
            List.of(
                    TestRankRules.shipped(),
                    TestRankRules.withDays(rank -> 4, rank -> 4, 0),
                    TestRankRules.withDays(rank -> 3, rank -> 5, 0),
                    TestRankRules.withDays(rank -> 3, rank -> 5, 2));

    /** One generated input: the rank held before, and the stored days, newest first. */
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
            int fastDropped = 0;
            for (Case c : cases) {
                int before = level(c.held());
                int after = level(RankBuffer.next(c.held(), c.days(), rules));
                if (c.held().isEmpty()) {
                    first++;
                } else if (after > before) {
                    rose++;
                } else if (after < before) {
                    fell++;
                } else {
                    stayed++;
                }
                if (RankBuffer.atRisk(c.held(), c.days(), rules).isPresent()) {
                    atRisk++;
                }
                // The same days with no marks end higher: a mark is what cost the rank.
                if (after < level(RankBuffer.next(c.held(), withoutFastDrop(c.days()), rules))) {
                    fastDropped++;
                }
            }
            assertThat(List.of(rose, fell, stayed, first, atRisk))
                    .as("rose, fell, stayed, first, at risk")
                    .allMatch(count -> count > 100);
            // Rarer where a marked day's count (2) is close to the ordinary one (5).
            assertThat(fastDropped).as("dropped by a mark").isGreaterThan(20);
        }
        assertThat(cases).anyMatch(c -> c.days().isEmpty());
        assertThat(cases).anyMatch(c -> c.days().size() == LONGEST);
    }

    @Test
    void theRankNeverRisesAboveTheHighestDayOfTheWindow() {
        forEveryCase(
                (c, rules, result) -> {
                    // With a full window the days alone bound the rank. With fewer days a held
                    // rank may simply be kept, so it joins the bound.
                    int highest = coversTheWindow(c, rules) ? NO_RANK : level(c.held());
                    for (Day day : window(c, rules)) {
                        highest = Math.max(highest, level(day));
                    }
                    assertThat(level(result)).as("%s", c).isLessThanOrEqualTo(highest);
                });
    }

    @Test
    void theRankNeverFallsBelowTheLowestDayOfTheWindow() {
        forEveryCase(
                (c, rules, result) -> {
                    // With fewer days than the window a rank above yours can't be earned yet, so
                    // the held rank joins the bound.
                    int lowest =
                            coversTheWindow(c, rules) ? Rank.LEGEND.ordinal() : level(c.held());
                    for (Day day : window(c, rules)) {
                        lowest = Math.min(lowest, level(day));
                    }
                    assertThat(level(result)).as("%s", c).isGreaterThanOrEqualTo(lowest);
                });
    }

    @Test
    void aRankIsEarnedOnlyByAFullStreakAtOrAboveIt() {
        forEveryCase(
                (c, rules, result) -> {
                    if (c.held().isEmpty() || level(result) <= level(c.held())) {
                        return;
                    }
                    int earnDays = rules.earnDays(result.orElseThrow());
                    // Fewer stored days than the earn days never earns.
                    assertThat(c.days()).as("%s", c).hasSizeGreaterThanOrEqualTo(earnDays);
                    assertThat(c.days().subList(0, earnDays))
                            .as("%s", c)
                            .allMatch(day -> level(day) >= level(result));
                });
    }

    @Test
    void aRankIsLostOnlyToAFullRunOfDaysBelowIt() {
        forEveryCase(
                (c, rules, result) -> {
                    if (level(result) >= level(c.held())) {
                        return;
                    }
                    // The rank just above the result is the one that broke the stack.
                    Rank lost = Rank.values()[level(result) + 1];
                    int run = newestDaysBelow(c.days(), lost);
                    assertThat(run)
                            .as("%s", c)
                            .isGreaterThanOrEqualTo(
                                    Math.max(1, leastPatience(c, lost, run, rules)));
                });
    }

    @Test
    void aRunWithNoMarkedDayNeverLosesARankBeforeItsDropDays() {
        forEveryCase(
                (c, rules, result) -> {
                    if (level(result) >= level(c.held())) {
                        return;
                    }
                    Rank lost = Rank.values()[level(result) + 1];
                    int run = newestDaysBelow(c.days(), lost);
                    if (c.days().subList(0, run).stream().noneMatch(day -> onFastDrop(day, lost))) {
                        assertThat(run).as("%s", c).isGreaterThanOrEqualTo(rules.dropDays(lost));
                    }
                });
    }

    @Test
    void marksNeverRaiseTheRank() {
        forEveryCase(
                (c, rules, result) -> {
                    // True whenever the marked count is the shorter one, as it is in every set.
                    for (Rank rank : Rank.values()) {
                        assertThat(rules.fastDropDays(rank))
                                .isLessThanOrEqualTo(rules.dropDays(rank));
                    }
                    assertThat(level(result))
                            .as("%s", c)
                            .isLessThanOrEqualTo(
                                    level(
                                            RankBuffer.next(
                                                    c.held(), withoutFastDrop(c.days()), rules)));
                });
    }

    @Test
    void aMarkCostsNothingBelowItsOwnRank() {
        forEveryCase(
                (c, rules, result) -> {
                    // A mark can only take its own rank (and so the ranks stacked on it). Whatever
                    // the unmarked days leave below the lowest marked rank is left as it is.
                    int unmarked =
                            level(RankBuffer.next(c.held(), withoutFastDrop(c.days()), rules));
                    int lowestMarked =
                            c.days().stream()
                                    .flatMap(day -> day.fastDropRank().stream())
                                    .mapToInt(Rank::ordinal)
                                    .min()
                                    .orElse(Integer.MAX_VALUE);
                    assertThat(level(result))
                            .as("%s", c)
                            .isGreaterThanOrEqualTo(Math.min(unmarked, lowestMarked - 1));
                });
    }

    @Test
    void theFirstRankIsTheNewestDay() {
        forEveryCase(
                (c, rules, result) -> {
                    if (c.held().isEmpty() && !c.days().isEmpty()) {
                        assertThat(result).as("%s", c).isEqualTo(c.days().getFirst().qualifying());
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
                        assertThat(RankBuffer.next(result, c.days(), rules))
                                .as("%s", c)
                                .isEqualTo(result));
    }

    @Test
    void atRiskIsAHeldRankWithDaysBelowAndDaysLeft() {
        forEveryCase(
                (c, rules, result) -> {
                    Optional<AtRisk> atRisk = RankBuffer.atRisk(c.held(), c.days(), rules);
                    if (atRisk.isEmpty()) {
                        return;
                    }
                    AtRisk risk = atRisk.get();
                    assertThat(risk.rank().ordinal())
                            .as("%s", c)
                            .isLessThanOrEqualTo(level(c.held()));
                    assertThat(risk.daysBelow()).as("%s", c).isPositive();
                    assertThat(risk.daysLeft()).as("%s", c).isPositive();
                    assertThat(risk.daysBelow() + risk.daysLeft())
                            .as("%s", c)
                            .isEqualTo(leastPatience(c, risk.rank(), risk.daysBelow(), rules));
                    assertThat(c.days().subList(0, risk.daysBelow()))
                            .as("%s", c)
                            .allMatch(day -> level(day) < risk.rank().ordinal());
                    if (c.days().size() > risk.daysBelow()) {
                        assertThat(level(c.days().get(risk.daysBelow())))
                                .as("%s", c)
                                .isGreaterThanOrEqualTo(risk.rank().ordinal());
                    }
                });
    }

    @Test
    void noRiskWhenTheNewestDayHoldsTheRank() {
        forEveryCase(
                (c, rules, result) -> {
                    if (c.days().isEmpty() || level(c.days().getFirst()) >= level(c.held())) {
                        assertThat(RankBuffer.atRisk(c.held(), c.days(), rules))
                                .as("%s", c)
                                .isEmpty();
                    }
                });
    }

    /** Like a JS callback {@code (c, rules, result) => void}; Java needs the shape declared. */
    @FunctionalInterface
    private interface Check {
        void check(Case c, RankRules rules, Optional<Rank> result);
    }

    private static void forEveryCase(Check check) {
        for (RankRules rules : RULE_SETS) {
            for (Case c : cases) {
                check.check(c, rules, RankBuffer.next(c.held(), c.days(), rules));
            }
        }
    }

    /** The newest days the buffer can read under these rules. */
    private static List<Day> window(Case c, RankRules rules) {
        return c.days().subList(0, Math.min(windowDays(rules), c.days().size()));
    }

    /** Whether there are enough stored days for every earn and drop count to be decided. */
    private static boolean coversTheWindow(Case c, RankRules rules) {
        return c.days().size() >= windowDays(rules);
    }

    private static int windowDays(RankRules rules) {
        int longest = 1;
        for (Rank rank : Rank.values()) {
            longest = Math.max(longest, Math.max(rules.earnDays(rank), rules.dropDays(rank)));
            longest = Math.max(longest, rules.fastDropDays(rank));
        }
        return longest;
    }

    private static int level(Optional<Rank> rank) {
        return rank.map(Rank::ordinal).orElse(NO_RANK);
    }

    private static int level(Day day) {
        return level(day.qualifying());
    }

    private static boolean onFastDrop(Day day, Rank rank) {
        return day.fastDropRank().filter(rank::equals).isPresent();
    }

    private static int newestDaysBelow(List<Day> days, Rank rank) {
        int run = 0;
        while (run < days.size() && level(days.get(run)) < rank.ordinal()) {
            run++;
        }
        return run;
    }

    /**
     * The fewest days below {@code rank} that any day of its newest run allows: a day marked for
     * the rank allows its fast-drop days, any other day its drop days.
     */
    private static int leastPatience(Case c, Rank rank, int run, RankRules rules) {
        int least = Integer.MAX_VALUE;
        for (Day day : c.days().subList(0, run)) {
            least =
                    Math.min(
                            least,
                            onFastDrop(day, rank)
                                    ? rules.fastDropDays(rank)
                                    : rules.dropDays(rank));
        }
        return least;
    }

    private static List<Day> withoutFastDrop(List<Day> days) {
        return days.stream().map(day -> Day.of(day.qualifying())).toList();
    }

    private static Optional<Rank> rank(int level) {
        return level == NO_RANK ? Optional.empty() : Optional.of(Rank.values()[level]);
    }

    /**
     * 0 to 60 days in streaks of 1 to 20; each streak is usually a step or two from the last. A
     * streak below Silver is marked for Silver one time in three, like days with known
     * high-interest debt; any other streak is marked for the rank just above it one time in ten.
     */
    private static List<Day> days(Random random) {
        int length = random.nextInt(LONGEST + 1);
        int top = Rank.values().length - 1;
        int level = random.nextInt(NO_RANK, top + 1);
        List<Day> days = new ArrayList<>();
        while (days.size() < length) {
            int streak = 1 + random.nextInt(20);
            Optional<Rank> mark = Optional.empty();
            if (level < Rank.SILVER.ordinal()) {
                mark = random.nextInt(3) == 0 ? Optional.of(Rank.SILVER) : Optional.empty();
            } else if (level < top && random.nextInt(10) == 0) {
                mark = rank(level + 1);
            }
            for (int i = 0; i < streak && days.size() < length; i++) {
                days.add(new Day(rank(level), mark));
            }
            level =
                    random.nextInt(4) == 0
                            ? random.nextInt(NO_RANK, top + 1)
                            : Math.clamp(level + random.nextInt(-2, 3), NO_RANK, top);
        }
        return days;
    }

    /** No rank one time in six; otherwise near one of the days, so the streaks bear on it. */
    private static Optional<Rank> held(Random random, List<Day> days) {
        if (random.nextInt(6) == 0) {
            return Optional.empty();
        }
        int top = Rank.values().length - 1;
        if (days.isEmpty() || random.nextInt(4) == 0) {
            return rank(random.nextInt(0, top + 1));
        }
        int near = level(days.get(random.nextInt(days.size())));
        return rank(Math.clamp(near + random.nextInt(-2, 3), 0, top));
    }
}
