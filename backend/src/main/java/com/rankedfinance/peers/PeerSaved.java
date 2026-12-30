package com.rankedfinance.peers;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The "spent less than you brought in" answer. Pure. */
final class PeerSaved {

    private PeerSaved() {}

    /**
     * True when income plus spending (money out is negative, refunds positive) over the window is
     * above zero, false when below. Empty when it is exactly zero: an exact tie is even, and a
     * window with no income and no spending has nothing to answer. Transfers are ignored.
     */
    static Optional<Boolean> spentLess(
            Map<YearMonth, List<MonthTotal>> totals, List<YearMonth> window) {
        BigDecimal net = BigDecimal.ZERO;
        for (YearMonth m : window) {
            for (MonthTotal total : totals.getOrDefault(m, List.of())) {
                if (total.kind() != CategoryKind.TRANSFER) {
                    net = net.add(total.amount());
                }
            }
        }
        return net.signum() == 0 ? Optional.empty() : Optional.of(net.signum() > 0);
    }
}
