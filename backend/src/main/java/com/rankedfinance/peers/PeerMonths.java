package com.rankedfinance.peers;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/** The months a peer comparison reads. Pure: the caller passes the month it considers complete. */
final class PeerMonths {

    static final int WINDOW_MONTHS = 12;
    static final int MIN_MONTHS = 3;

    private PeerMonths() {}

    /**
     * The last 12 complete months, oldest first. A month counts when it is after {@code
     * firstDataMonth} (the month of the oldest transaction, which is only partly there) and no
     * later than {@code lastComplete}; a month with no rows still counts. Fewer than 3 months is an
     * empty list (not enough to compare).
     */
    static List<YearMonth> window(YearMonth firstDataMonth, YearMonth lastComplete) {
        YearMonth start = lastComplete.minusMonths(WINDOW_MONTHS - 1L);
        if (!firstDataMonth.isBefore(start)) {
            start = firstDataMonth.plusMonths(1);
        }
        List<YearMonth> months = new ArrayList<>();
        for (YearMonth m = start; !m.isAfter(lastComplete); m = m.plusMonths(1)) {
            months.add(m);
        }
        return months.size() < MIN_MONTHS ? List.of() : List.copyOf(months);
    }
}
