package com.rankedfinance.plan;

import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A personal goal. afterRank is the ladder gap it sits in (null means before every rank); position
 * orders goals within a gap, 0 to n-1. targetDate and accountId are optional.
 */
public record PlanGoal(
        UUID id,
        String name,
        BigDecimal targetAmount,
        LocalDate targetDate,
        UUID accountId,
        Rank afterRank,
        int position) {}
