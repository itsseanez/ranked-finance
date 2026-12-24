package com.rankedfinance.ranks;

import java.time.LocalDate;
import java.util.List;

/**
 * The Ranks page. rank is the held rank's key and since the day it began; both are null while
 * unranked. atRisk is null unless a held rank has started to slip. paused is null unless every rule
 * is met today but one still has a countdown from earlier failing days (never both at once). ladder
 * has every rank, lowest first; history is the newest change first. growth is the yearly growth
 * after inflation that projected dates assume for investments, such as "0.07".
 */
public record RanksResponse(
        String rank,
        LocalDate since,
        String currency,
        String growth,
        AtRiskView atRisk,
        PausedView paused,
        List<RankView> ladder,
        List<RankHistoryEntry> history) {}
