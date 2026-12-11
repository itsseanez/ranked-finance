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
 * @param statuses each rank's own rule on its own, including ranks above the qualifying one, so the
 *     ladder can show progress
 */
public record RankResult(Optional<Rank> qualifying, Map<Rank, Status> statuses) {

    /**
     * @param outcome this rank's own rule on its own, ignoring the ranks below it
     * @param lockedReason a stable code (never display text) for what the user must do before this
     *     rank can be worked out, or null
     * @param staleAccountIds the stale accounts this rank reads, in the order of the day's accounts
     * @param hint a stable code for something the user can do to make the number more accurate,
     *     which doesn't change the outcome, or null
     * @param hintAccountId the account the hint asks the user to act on, or null
     */
    public record Status(
            Outcome outcome,
            Progress progress,
            String lockedReason,
            List<UUID> staleAccountIds,
            String hint,
            UUID hintAccountId) {

        public Status {
            staleAccountIds = List.copyOf(staleAccountIds);
        }

        /** A status with no hint. */
        public Status(
                Outcome outcome,
                Progress progress,
                String lockedReason,
                List<UUID> staleAccountIds) {
            this(outcome, progress, lockedReason, staleAccountIds, null, null);
        }

        /** A status with no stale accounts and no hint. */
        public Status(Outcome outcome, Progress progress, String lockedReason) {
            this(outcome, progress, lockedReason, List.of(), null, null);
        }

        Status withHint(String hint, UUID accountId) {
            return new Status(outcome, progress, lockedReason, staleAccountIds, hint, accountId);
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
