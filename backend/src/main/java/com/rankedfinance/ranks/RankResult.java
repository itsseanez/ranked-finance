package com.rankedfinance.ranks;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * What one day's facts qualify for.
 *
 * @param qualifying the highest rank met along with every rank below it; empty when not even the
 *     first rank is met
 * @param fastDropRank the rank today's numbers cost on its fast count instead of its ordinary drop
 *     days: Silver, on a day with a debt known to be over the APR limit. It is set whatever else
 *     the day misses, and empty on every other day, including a day that is below Silver only
 *     because a lower rank slipped or a debt has no APR yet.
 * @param statuses each rank's own rule on its own, including ranks above the qualifying one, so the
 *     ladder can show progress
 */
public record RankResult(
        Optional<Rank> qualifying, Optional<Rank> fastDropRank, Map<Rank, Status> statuses) {

    /**
     * @param outcome this rank's own rule on its own, ignoring the ranks below it
     * @param lockedReason a stable code (never display text) for what the user must do before this
     *     rank can be worked out, or null
     * @param staleAccountIds the stale accounts this rank reads, in the order of the day's accounts
     */
    public record Status(
            Outcome outcome, Progress progress, String lockedReason, List<UUID> staleAccountIds) {

        public Status {
            staleAccountIds = List.copyOf(staleAccountIds);
        }

        /** A status with no stale accounts. */
        public Status(Outcome outcome, Progress progress, String lockedReason) {
            this(outcome, progress, lockedReason, List.of());
        }

        public boolean met() {
            return outcome == Outcome.MET;
        }
    }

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
