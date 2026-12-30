package com.rankedfinance.peers;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import org.junit.jupiter.api.Test;

/** The less / more / none wording behind each debt and asset row. */
class PeerStandingTest {

    /** Cut points p1..p99 from a function of the percentile. */
    private static List<BigDecimal> cuts(IntFunction<String> valueAt) {
        List<BigDecimal> cuts = new ArrayList<>();
        for (int p = 1; p <= 99; p++) {
            cuts.add(new BigDecimal(valueAt.apply(p)));
        }
        return cuts;
    }

    // p1..p30 = 0 (no debt), then p31 = 1,000.00 ... p99 = 69,000.00; the median p50 is 20,000.00
    private static final List<BigDecimal> DEBT =
            cuts(p -> p <= 30 ? "0.00" : (p - 30) * 1000 + ".00");

    // p1 = 1,000.00 ... p99 = 99,000.00
    private static final List<BigDecimal> THOUSANDS = cuts(p -> p * 1000 + ".00");

    // p1..p10 = 0 (no savings), then p11 = 500.00, p12 = 1,000.00, ...
    private static final List<BigDecimal> ASSETS =
            cuts(p -> p <= 10 ? "0.00" : (p - 10) * 500 + ".00");

    @Test
    void zeroDebtIsNone() {
        assertThat(PeerStanding.lowerIsBetter(DEBT, new BigDecimal("0.00")))
                .isEqualTo(new PeerStanding("none", 30));
    }

    @Test
    void belowMedianIsLess() {
        // 20,500.00 sits at p20 of THOUSANDS (median 50,000.00): less debt than about 80%.
        assertThat(PeerStanding.lowerIsBetter(THOUSANDS, new BigDecimal("20500.00")))
                .isEqualTo(new PeerStanding("less", 80));
    }

    @Test
    void aboveMedianIsMore() {
        assertThat(PeerStanding.lowerIsBetter(THOUSANDS, new BigDecimal("70000.00")))
                .isEqualTo(new PeerStanding("more", 70));
        // Exactly the median reads "more" too.
        assertThat(PeerStanding.lowerIsBetter(THOUSANDS, new BigDecimal("50000.00")))
                .isEqualTo(new PeerStanding("more", 50));
    }

    @Test
    void beyondTopIsMore99() {
        // SCF caps debt-to-income at 1000.00 for households with debt and no income.
        List<BigDecimal> dti = cuts(p -> p == 99 ? "1000.00" : p + ".00");
        assertThat(PeerStanding.lowerIsBetter(dti, new BigDecimal("1500.00")))
                .isEqualTo(new PeerStanding("more", 99));
        assertThat(PeerStanding.lowerIsBetter(THOUSANDS, new BigDecimal("5000000.00")))
                .isEqualTo(new PeerStanding("more", 99));
    }

    @Test
    void lessNeverReadsAbove99() {
        // Below p1 of debt: "less than about 99%", never 100%.
        assertThat(PeerStanding.lowerIsBetter(THOUSANDS, new BigDecimal("10.00")))
                .isEqualTo(new PeerStanding("less", 99));
    }

    @Test
    void zeroAssetIsNone() {
        assertThat(PeerStanding.higherIsBetter(ASSETS, new BigDecimal("0.00")))
                .isEqualTo(new PeerStanding("none", 10));
        // No zero cut at all: none, like at least 1%.
        assertThat(PeerStanding.higherIsBetter(THOUSANDS, BigDecimal.ZERO))
                .isEqualTo(new PeerStanding("none", 1));
    }

    @Test
    void assetAboveCutsIsMore() {
        assertThat(PeerStanding.higherIsBetter(ASSETS, new BigDecimal("2600.00")))
                .isEqualTo(new PeerStanding("more", 15));
        assertThat(PeerStanding.higherIsBetter(ASSETS, new BigDecimal("99999999.00")))
                .isEqualTo(new PeerStanding("more", 99));
    }

    @Test
    void underwaterHomeEquityIsLess() {
        assertThat(PeerStanding.higherIsBetter(THOUSANDS, new BigDecimal("-5000.00")))
                .isEqualTo(new PeerStanding("less", 99));
    }
}
