package com.rankedfinance.ranks;

import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import com.rankedfinance.user.EstimateView;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Everything the Ranks page knows about today, before any date estimate: the owner's date, the
 * facts and rule results from it, and the held rank with its warning and any drop to earn back.
 * Other features read it through {@link RankService#today}.
 *
 * @param held the rank held now; empty while unranked
 * @param atRisk the 14-day warning, when the held rank is at risk
 * @param droppedFrom the rank held before the newest drop, while the held rank is still below it
 * @param flows money moving in and out, read in the same pass as the facts, for estimating dates
 * @param estimateView the growth rate the user's projected dates assume; never used for a rank
 */
public record RankToday(
        LocalDate today,
        RankFacts facts,
        RankResult result,
        RankRules rules,
        Optional<Rank> held,
        Optional<RankBuffer.AtRisk> atRisk,
        Optional<Rank> droppedFrom,
        String currency,
        Flows flows,
        EstimateView estimateView) {

    /**
     * What a date estimate reads besides the rule facts. Never used to decide a rank.
     *
     * @param growingAssets today's investment, retirement, HSA, and crypto balances, as Legend
     *     counts them: the part of {@link RankFacts#investedAssets} that grows
     * @param monthlyContributions the entered monthly payroll contributions
     * @param spendingMonths the complete months Gold's average reads ({@link
     *     SpendingMonths#eligible}), newest first
     * @param monthlyTotals the category totals of at least those months
     */
    public record Flows(
            BigDecimal growingAssets,
            BigDecimal monthlyContributions,
            List<YearMonth> spendingMonths,
            Map<YearMonth, List<MonthTotal>> monthlyTotals) {

        public Flows {
            spendingMonths = List.copyOf(spendingMonths);
            monthlyTotals = Map.copyOf(monthlyTotals);
        }

        /** Nothing known: no growing assets, no contributions, no history. */
        public static Flows none() {
            return new Flows(BigDecimal.ZERO, BigDecimal.ZERO, List.of(), Map.of());
        }
    }
}
