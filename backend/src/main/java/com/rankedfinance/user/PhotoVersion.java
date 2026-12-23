package com.rankedfinance.user;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

/**
 * A profile photo's version: its {@code updated_at} in microseconds since the epoch, as text. It is
 * the photo's ETag (in quotes) and the {@code photoVersion} the API sends beside {@code hasPhoto},
 * so the frontend asks for {@code /api/v1/people/{id}/photo?v=<photoVersion>} and a changed photo
 * gets a new URL at once, despite the five-minute cache.
 */
public final class PhotoVersion {

    private PhotoVersion() {}

    /** The version for a photo last changed at {@code updatedAt}; null when there's no photo. */
    public static String of(OffsetDateTime updatedAt) {
        return updatedAt == null
                ? null
                : Long.toString(ChronoUnit.MICROS.between(Instant.EPOCH, updatedAt.toInstant()));
    }
}
