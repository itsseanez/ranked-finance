package com.rankedfinance.ranks;

import com.rankedfinance.ranks.RankResult.Status;

/**
 * What a rank's rule measures. Ranks on the same measure are fixed by the same money, so keeping a
 * higher one also fixes the lower ones. Pure: no data, only the rank and its evaluated status.
 */
enum RiskMeasure {
    ACCOUNTS,
    EMERGENCY_FUND,
    DEBT,
    INVESTED_ASSETS;

    /** The measure a rank's rule reads. */
    static RiskMeasure of(Rank rank, Status status) {
        // A switch expression over an enum must cover every value, like an exhaustive TS switch.
        return switch (rank) {
            case IRON -> ACCOUNTS;
            case BRONZE, GOLD -> EMERGENCY_FUND;
            case SILVER, PLATINUM -> DEBT;
            case DIAMOND, MASTER, GRANDMASTER, LEGEND -> INVESTED_ASSETS;
        };
    }
}
