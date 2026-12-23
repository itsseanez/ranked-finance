package com.rankedfinance.networth;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class SparklinesTest {

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static List<BigDecimal> points(String... values) {
        return java.util.Arrays.stream(values).map(BigDecimal::new).toList();
    }

    @Test
    void risingIsPositive() {
        assertThat(Sparklines.percent(points("100.00", "112.30"))).isEqualTo("12.3");
    }

    @Test
    void fallingIsNegative() {
        assertThat(Sparklines.percent(points("3100.00", "2356.00"))).isEqualTo("-24.0");
    }

    @Test
    void debtPaidDownIsNegative() {
        assertThat(Sparklines.percent(points("3000.00", "2000.00"))).isEqualTo("-33.3");
    }

    @Test
    void flatIsZero() {
        assertThat(Sparklines.percent(points("50.00", "50.00"))).isEqualTo("0.0");
    }

    @Test
    void firstZeroIsNull() {
        assertThat(Sparklines.percent(points("0.00", "10.00"))).isNull();
    }

    @Test
    void bothZeroIsZero() {
        assertThat(Sparklines.percent(points("0.00", "0.00"))).isEqualTo("0.0");
    }

    @Test
    void negativeFirstUsesAbsolute() {
        assertThat(Sparklines.percent(points("-200.00", "-100.00"))).isEqualTo("50.0");
    }

    @Test
    void roundsHalfUp() {
        assertThat(Sparklines.percent(points("1000.00", "1000.50"))).isEqualTo("0.1");
    }

    @Test
    void onePointIsNull() {
        assertThat(Sparklines.percent(points("5.00"))).isNull();
    }

    @Test
    void usesFirstAndLastOfTheList() {
        assertThat(Sparklines.percent(points("100", "999", "150"))).isEqualTo("50.0");
    }

    @Test
    void fillCarriesForwardGaps() {
        var snapshots = new TreeMap<LocalDate, BigDecimal>();
        snapshots.put(LocalDate.of(2026, 11, 28), d("10"));
        snapshots.put(LocalDate.of(2026, 12, 2), d("20"));

        var result =
                Sparklines.fill(
                        LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 4), snapshots, d("30"));

        assertThat(result).containsExactly(d("10"), d("20"), d("20"), d("30"));
    }

    @Test
    void fillStartsAtFirstSnapshotWhenAccountIsNew() {
        var snapshots = new TreeMap<LocalDate, BigDecimal>();
        snapshots.put(LocalDate.of(2026, 12, 3), d("7"));

        var result =
                Sparklines.fill(
                        LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 4), snapshots, d("8"));

        assertThat(result).containsExactly(d("7"), d("8"));
    }

    @Test
    void fillWithOnlyLiveIsOnePoint() {
        var result =
                Sparklines.fill(
                        LocalDate.of(2026, 12, 1),
                        LocalDate.of(2026, 12, 4),
                        new TreeMap<>(),
                        d("5"));

        assertThat(result).containsExactly(d("5"));
    }

    @Test
    void fillWithNothingIsEmpty() {
        var result =
                Sparklines.fill(
                        LocalDate.of(2026, 12, 1),
                        LocalDate.of(2026, 12, 4),
                        new TreeMap<>(),
                        null);

        assertThat(result).isEmpty();
    }

    @Test
    void fillWithoutLiveCarriesLastValueToTheEndDate() {
        var snapshots = new TreeMap<LocalDate, BigDecimal>();
        snapshots.put(LocalDate.of(2026, 11, 28), d("10"));

        var result =
                Sparklines.fill(
                        LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3), snapshots, null);

        assertThat(result).containsExactly(d("10"), d("10"), d("10"));
    }
}
