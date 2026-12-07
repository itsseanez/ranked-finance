package com.rankedfinance.ranks;

import com.rankedfinance.ranks.RankResult.Parts;
import com.rankedfinance.ranks.RankResult.Progress;
import com.rankedfinance.ranks.RankResult.Status;

/**
 * What a rank's rule measures. Ranks on the same measure are fixed by the same money, so keeping a
 * higher one also fixes the lower ones. Pure: no data, only the rank and its evaluated status.
 */
enum RiskMeasure {
    ACCOUNTS,
    EMERGENCY_FUND,
    DEBT,
    INVESTING,
    NET_WORTH,
    INVESTED_ASSETS;

    /** Platinum has two parts, and the debt part is the one that comes first when both slip. */
    static RiskMeasure of(Rank rank, Status status) {
        // A switch expression over an enum must cover every value, like an exhaustive TS switch.
        return switch (rank) {
            case IRON -> ACCOUNTS;
            case BRONZE, GOLD -> EMERGENCY_FUND;
            case SILVER -> DEBT;
            case PLATINUM ->
                    status.progress() instanceof Parts parts && parts.debt().count() == 0
                            ? INVESTING
                            : DEBT;
            case DIAMOND, MASTER, GRANDMASTER -> NET_WORTH;
            case LEGEND -> INVESTED_ASSETS;
        };
    }

    /** The progress on this measure: Platinum's matching part, or the status's own progress. */
    Progress progressOf(Status status) {
        if (status.progress() instanceof Parts parts) {
            return this == INVESTING ? parts.invested() : parts.debt();
        }
        return status.progress();
    }
}
