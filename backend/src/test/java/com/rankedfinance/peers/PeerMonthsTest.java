package com.rankedfinance.peers;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import org.junit.jupiter.api.Test;

/** The months a peer comparison reads: complete ones after the partly-filled first month. */
class PeerMonthsTest {

    private static final YearMonth LAST = YearMonth.of(2026, 10);

    @Test
    void twelveWhenHistoryIsLong() {
        var window = PeerMonths.window(YearMonth.of(2020, 1), LAST);

        assertThat(window).hasSize(12);
        assertThat(window.getFirst()).isEqualTo(YearMonth.of(2025, 11));
        assertThat(window.getLast()).isEqualTo(LAST);
    }

    @Test
    void startsAfterPartialFirstMonth() {
        var window = PeerMonths.window(YearMonth.of(2026, 4), LAST);

        assertThat(window).hasSize(6);
        assertThat(window.getFirst()).isEqualTo(YearMonth.of(2026, 5));
    }

    @Test
    void emptyUnderThree() {
        assertThat(PeerMonths.window(YearMonth.of(2026, 8), LAST)).isEmpty();
        assertThat(PeerMonths.window(YearMonth.of(2026, 7), LAST)).hasSize(3);
    }

    @Test
    void gapMonthsStillCount() {
        // The window is by calendar, so a month with no transactions is still a month.
        assertThat(PeerMonths.window(YearMonth.of(2026, 6), LAST)).hasSize(4);
    }
}
