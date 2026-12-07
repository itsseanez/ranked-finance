package com.rankedfinance.ranks;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

/**
 * What one day's facts qualify for.
 *
 * @param qualifying the highest rank met along with every rank below it; empty when not even the
 *     first rank is met
 * @param graceRank the first rank that isn't met, when it is missed only for something the app
 *     doesn't know yet (a debt with no APR entered) and every rank below it is met. Such a day
 *     still doesn't count toward earning that rank, but the buffer gives a holder the rank's grace
 *     days before taking it away. Empty on every other day.
 * @param statuses each rank's own rule on its own, including ranks above the qualifying one, so the
 *     ladder can show progress
 */
public record RankResult(
        Optional<Rank> qualifying, Optional<Rank> graceRank, Map<Rank, Status> statuses) {

    /**
     * @param met whether this rank's own rule is met, ignoring the ranks below it
     * @param lockedReason a stable code (never display text) for what the user must do before this
     *     rank can be worked out, or null
     */
    public record Status(boolean met, Progress progress, String lockedReason) {}

    // A sealed interface lists every type that may implement it, like a TypeScript union:
    // type Progress = Target | Remaining | Parts | None.
    public sealed interface Progress {}

    /** An amount to reach: {@code current} out of {@code target}. */
    public record Target(BigDecimal current, BigDecimal target) implements Progress {}

    /** Debts still in the way: how many, and their total balance. */
    public record Remaining(int count, BigDecimal amount) implements Progress {}

    /** Platinum's two parts. */
    public record Parts(Remaining debt, Target invested) implements Progress {}

    /** Nothing to measure, or the target can't be worked out yet. */
    public record None() implements Progress {}
}
