package com.rankedfinance.peers;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import org.junit.jupiter.api.Test;

/** The percentile lookup: the highest percentile whose cut point is at or below the value. */
class PeerPercentilesTest {

    /** Cut points p1..p99 from a function of the percentile. */
    private static List<BigDecimal> cuts(IntFunction<String> valueAt) {
        List<BigDecimal> cuts = new ArrayList<>();
        for (int p = 1; p <= 99; p++) {
            cuts.add(new BigDecimal(valueAt.apply(p)));
        }
        return cuts;
    }

    // p1 = 1,000.00, p2 = 2,000.00, ... p99 = 99,000.00
    private static final List<BigDecimal> THOUSANDS = cuts(p -> p * 1000 + ".00");

    @Test
    void belowFirstCutIsZero() {
        assertThat(PeerPercentiles.standing(THOUSANDS, new BigDecimal("999.99"))).isZero();
        assertThat(PeerPercentiles.standing(THOUSANDS, new BigDecimal("-5000.00"))).isZero();
    }

    @Test
    void exactCutCounts() {
        assertThat(PeerPercentiles.standing(THOUSANDS, new BigDecimal("1000.00"))).isEqualTo(1);
        assertThat(PeerPercentiles.standing(THOUSANDS, new BigDecimal("50000.00"))).isEqualTo(50);
        assertThat(PeerPercentiles.standing(THOUSANDS, new BigDecimal("49999.99"))).isEqualTo(49);
        assertThat(PeerPercentiles.standing(THOUSANDS, new BigDecimal("50000.01"))).isEqualTo(50);
        // Repeated cut points (many households at exactly zero): the highest one at or below.
        List<BigDecimal> zeros = cuts(p -> p < 10 ? "-100.00" : p <= 20 ? "0.00" : p + "00.00");
        assertThat(PeerPercentiles.standing(zeros, BigDecimal.ZERO)).isEqualTo(20);
    }

    @Test
    void aboveTopIs99() {
        assertThat(PeerPercentiles.standing(THOUSANDS, new BigDecimal("99000.00"))).isEqualTo(99);
        assertThat(PeerPercentiles.standing(THOUSANDS, new BigDecimal("12345678.90")))
                .isEqualTo(99);
    }

    @Test
    void negativeNetWorthLooksUp() {
        // p1 = -50,000, p2 = -20,000, p3 = -5,000, then 0 and up by 1,000.
        List<BigDecimal> cuts =
                cuts(
                        p ->
                                switch (p) {
                                    case 1 -> "-50000.00";
                                    case 2 -> "-20000.00";
                                    case 3 -> "-5000.00";
                                    default -> (p - 4) * 1000 + ".00";
                                });
        assertThat(PeerPercentiles.standing(cuts, new BigDecimal("-10000.00"))).isEqualTo(2);
        assertThat(PeerPercentiles.standing(cuts, new BigDecimal("-60000.00"))).isZero();
        assertThat(PeerPercentiles.standing(cuts, new BigDecimal("-50000.00"))).isEqualTo(1);
        assertThat(PeerPercentiles.standing(cuts, new BigDecimal("0.00"))).isEqualTo(4);
    }
}
