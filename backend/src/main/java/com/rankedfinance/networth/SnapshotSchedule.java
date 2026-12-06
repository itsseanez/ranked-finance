package com.rankedfinance.networth;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

/** Decides which day the daily fill may write through. Pure: the instant and zone come in. */
final class SnapshotSchedule {

    /** Local time of day when "today's" closing balance gets written. */
    static final LocalTime FILL_AT = LocalTime.of(6, 0);

    private SnapshotSchedule() {}

    /**
     * The last date to fill: today in the owner's zone once the local time reaches {@code fillAt},
     * otherwise yesterday.
     */
    static LocalDate through(Instant now, ZoneId zone, LocalTime fillAt) {
        var local = now.atZone(zone);
        return local.toLocalTime().isBefore(fillAt)
                ? local.toLocalDate().minusDays(1)
                : local.toLocalDate();
    }
}
