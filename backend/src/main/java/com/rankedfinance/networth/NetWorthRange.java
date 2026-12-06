package com.rankedfinance.networth;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.time.LocalDate;

/** The chart ranges. Daily points for 30 days and a year; one point a week for everything. */
public enum NetWorthRange {
    THIRTY_DAYS("30d", 29, 1),
    ONE_YEAR("1y", 364, 1),
    ALL("all", -1, 7);

    private final String key;
    private final int daysBack;
    private final int stepDays;

    NetWorthRange(String key, int daysBack, int stepDays) {
        this.key = key;
        this.daysBack = daysBack;
        this.stepDays = stepDays;
    }

    public String key() {
        return key;
    }

    int stepDays() {
        return stepDays;
    }

    /** First day to read, or null for "from the first row there is". */
    LocalDate from(LocalDate today) {
        return daysBack < 0 ? null : today.minusDays(daysBack);
    }

    public static NetWorthRange parse(String value) {
        for (NetWorthRange range : values()) {
            if (range.key.equals(value)) {
                return range;
            }
        }
        throw new ApiException(ErrorCode.VALIDATION_FAILED, "Range must be 30d, 1y, or all.");
    }
}
