package com.rankedfinance.ranks;

import java.time.LocalDate;
import java.util.List;

/**
 * The Ranks page. rank is the held rank's key and since the day it began; both are null while
 * unranked. atRisk is null unless a held rank has started to slip. ladder has every rank, lowest
 * first; history is the newest change first. estimates is the growth rate the dates assume.
 */
public record RanksResponse(
        String rank,
        LocalDate since,
        String currency,
        AtRiskView atRisk,
        List<RankView> ladder,
        List<RankHistoryEntry> history,
        EstimatesView estimates) {}
