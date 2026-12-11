package com.rankedfinance.networth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class NetWorthRangeTest {

    @Test
    void yearToDateStartsOnTheFirstOfJanuary() {
        assertThat(NetWorthRange.parse("ytd").from(LocalDate.of(2026, 12, 11)))
                .isEqualTo(LocalDate.of(2026, 1, 1));
    }

    @Test
    void onNewYearsDayYearToDateIsJustToday() {
        assertThat(NetWorthRange.parse("ytd").from(LocalDate.of(2027, 1, 1)))
                .isEqualTo(LocalDate.of(2027, 1, 1));
    }

    @Test
    void yearToDateHasDailyPoints() {
        assertThat(NetWorthRange.parse("ytd").stepDays()).isEqualTo(1);
    }
}
