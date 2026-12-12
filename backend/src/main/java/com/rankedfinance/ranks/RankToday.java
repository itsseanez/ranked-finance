package com.rankedfinance.ranks;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Everything the Ranks page knows about today, before any date estimate: the owner's date, the
 * facts and rule results from it, and the held rank with its warning and any drop to earn back.
 * Other features read it through {@link RankService#today}.
 *
 * @param held the rank held now; empty while unranked
 * @param atRisk the 14-day warning, when the held rank is at risk
 * @param droppedFrom the rank held before the newest drop, while the held rank is still below it
 */
public record RankToday(
        LocalDate today,
        RankFacts facts,
        RankResult result,
        RankRules rules,
        Optional<Rank> held,
        Optional<RankBuffer.AtRisk> atRisk,
        Optional<Rank> droppedFrom,
        String currency) {}
