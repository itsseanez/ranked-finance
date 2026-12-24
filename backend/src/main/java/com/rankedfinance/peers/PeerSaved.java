package com.rankedfinance.peers;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/** The "spent less than you brought in" answer. Pure. */
final class PeerSaved {

    private PeerSaved() {}

    /**
     * True when income plus spending (money out is negative, refunds positive) over the window is
     * above zero. Transfers are ignored; equal is not "less".
     */
    static boolean spentLess(Map<YearMonth, List<MonthTotal>> totals, List<YearMonth> window) {
        BigDecimal net = BigDecimal.ZERO;
        for (YearMonth m : window) {
            for (MonthTotal total : totals.getOrDefault(m, List.of())) {
                if (total.kind() != CategoryKind.TRANSFER) {
                    net = net.add(total.amount());
                }
            }
        }
        return net.signum() > 0;
    }
}
