package com.rankedfinance.ranks;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A source of rank dates other than the current pace, which the {@code plan} feature supplies. It
 * lives here so {@code ranks} never imports {@code plan}; the plan implements it.
 */
public interface RankDates {

    /** Each rank's date for the household, or empty for "no plan dates; use the pace". */
    Optional<Map<Rank, Projection>> datesFor(UUID householdId, RankToday today);
}
