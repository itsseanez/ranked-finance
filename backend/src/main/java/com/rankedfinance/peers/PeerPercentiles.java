package com.rankedfinance.peers;

import java.math.BigDecimal;
import java.util.List;

/** Where a household's value falls among a group's cut points. Pure. */
final class PeerPercentiles {

    private PeerPercentiles() {}

    /**
     * The highest percentile whose cut point is at or below {@code value}, from 0 (below p1) to 99.
     *
     * @param cuts the cut points p1 to p99, in order (index 0 is p1)
     */
    static int standing(List<BigDecimal> cuts, BigDecimal value) {
        int standing = 0;
        for (int i = 0; i < cuts.size(); i++) {
            if (cuts.get(i).compareTo(value) <= 0) {
                standing = i + 1;
            }
        }
        return standing;
    }
}
