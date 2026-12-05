package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SyncBackoffTest {

    @Test
    void scheduleIsOneFiveThirtyMinutesTwoHoursThenSixHours() {
        assertThat(SyncBackoff.delayAfterFailure(1)).contains(Duration.ofMinutes(1));
        assertThat(SyncBackoff.delayAfterFailure(2)).contains(Duration.ofMinutes(5));
        assertThat(SyncBackoff.delayAfterFailure(3)).contains(Duration.ofMinutes(30));
        assertThat(SyncBackoff.delayAfterFailure(4)).contains(Duration.ofHours(2));
        for (int attempts = 5; attempts <= 7; attempts++) {
            assertThat(SyncBackoff.delayAfterFailure(attempts)).contains(Duration.ofHours(6));
        }
    }

    @Test
    void givesUpAtEightAttempts() {
        assertThat(SyncBackoff.delayAfterFailure(8)).isEqualTo(Optional.empty());
        assertThat(SyncBackoff.delayAfterFailure(20)).isEqualTo(Optional.empty());
    }
}
