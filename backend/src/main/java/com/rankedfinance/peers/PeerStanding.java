package com.rankedfinance.peers;

import java.math.BigDecimal;
import java.util.List;

/**
 * How a household's value reads against a group's cut points: "none" (a zero value, "No debt, like
 * X% of …" or "None yet, like X% of …"), "less" ("less than about X%"), or "more" ("more than about
 * X%"). The percent is always 1 to 99, so a row never reads "more than 0%" or "less than 100%".
 * Pure.
 *
 * @param kind "none", "less", or "more"
 * @param percent 1 to 99
 */
record PeerStanding(String kind, int percent) {

    static final String NONE = "none";
    static final String LESS = "less";
    static final String MORE = "more";

    /** Index of p50 in the cut points (index 0 is p1). */
    private static final int MEDIAN = 49;

    /**
     * For a value where less is better (total debt, debt-to-income). Zero is "none"; below the
     * median is "less" than {@code 100 − standing}; at or above it, "more" than {@code standing}. A
     * value above every cut point (SCF caps debt-to-income at 1000.00) is "more" than 99%.
     */
    static PeerStanding lowerIsBetter(List<BigDecimal> cuts, BigDecimal value) {
        if (value.signum() == 0) {
            return none(cuts);
        }
        int standing = PeerPercentiles.standing(cuts, value);
        if (value.compareTo(cuts.get(MEDIAN)) < 0) {
            return new PeerStanding(LESS, clamp(100 - standing));
        }
        return new PeerStanding(MORE, clamp(standing));
    }

    /**
     * For a value where more is better (cash, retirement, investments, home equity). Zero is
     * "none"; at or above p1 is "more" than {@code standing}; below p1 (an underwater home) is
     * "less" than 99%.
     */
    static PeerStanding higherIsBetter(List<BigDecimal> cuts, BigDecimal value) {
        if (value.signum() == 0) {
            return none(cuts);
        }
        int standing = PeerPercentiles.standing(cuts, value);
        if (standing >= 1) {
            return new PeerStanding(MORE, clamp(standing));
        }
        return new PeerStanding(LESS, 99);
    }

    /** Zero, like the share of the group at zero: the highest percentile whose cut is ≤ 0. */
    private static PeerStanding none(List<BigDecimal> cuts) {
        return new PeerStanding(NONE, clamp(PeerPercentiles.standing(cuts, BigDecimal.ZERO)));
    }

    private static int clamp(int percent) {
        return Math.clamp(percent, 1, 99);
    }
}
