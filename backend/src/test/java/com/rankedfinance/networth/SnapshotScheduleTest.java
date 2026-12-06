package com.rankedfinance.networth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class SnapshotScheduleTest {

    static final ZoneId LA = ZoneId.of("America/Los_Angeles");

    private LocalDate through(String instant, ZoneId zone) {
        return SnapshotSchedule.through(Instant.parse(instant), zone, SnapshotSchedule.FILL_AT);
    }

    @Test
    void fillUsesTheOwnersDateAndSixAm() {
        // 11:30 PM Dec 6 in Los Angeles: the UTC date is already Dec 7, but never fill Dec 7.
        assertThat(through("2026-12-07T07:30:00Z", LA)).isEqualTo(LocalDate.of(2026, 12, 6));
        // 5:59 AM Dec 7: not yet time to write today.
        assertThat(through("2026-12-07T13:59:00Z", LA)).isEqualTo(LocalDate.of(2026, 12, 6));
        // 6:00 AM Dec 7.
        assertThat(through("2026-12-07T14:00:00Z", LA)).isEqualTo(LocalDate.of(2026, 12, 7));
    }

    @Test
    void dstMorningStillUsesLocalSixAm() {
        // 6:00 AM EDT on the day clocks spring forward.
        assertThat(through("2027-03-14T10:00:00Z", ZoneId.of("America/New_York")))
                .isEqualTo(LocalDate.of(2027, 3, 14));
    }
}
