package com.rankedfinance.sync;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the sync jobs that webhooks and the hourly catch-up put in the queue (ADR 0020).
 * {@code @Scheduled} makes Spring call a method on a timer from its own thread, like a {@code
 * setInterval}; SchedulingConfig turns scheduling on only when the worker is enabled.
 */
@Component
public class SyncWorker {

    private static final Logger log = LoggerFactory.getLogger(SyncWorker.class);
    private static final Duration CATCH_UP_AFTER = Duration.ofHours(24);

    private final SyncJobRepository jobs;
    private final ConnectionRepository connections;
    private final ConnectionSyncer syncer;
    private final Clock clock;
    private final boolean enabled;

    public SyncWorker(
            SyncJobRepository jobs,
            ConnectionRepository connections,
            ConnectionSyncer syncer,
            Clock clock,
            @Value("${app.sync.worker-enabled:true}") boolean enabled) {
        this.jobs = jobs;
        this.connections = connections;
        this.syncer = syncer;
        this.clock = clock;
        this.enabled = enabled;
    }

    /** Runs jobs until none is ready. A retried job waits in the queue, so this always ends. */
    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.SECONDS)
    public void drain() {
        Optional<SyncJob> job;
        while ((job = jobs.claimNext(clock.instant())).isPresent()) {
            run(job.get());
        }
    }

    private void run(SyncJob job) {
        connections.markSyncAttempt(job.userId(), job.connectionId(), clock.instant());
        SyncOutcome outcome;
        try {
            outcome = syncer.sync(job.userId(), job.connectionId());
        } catch (RuntimeException e) {
            // One bad job must not stop the others. Nothing from the exception is logged: it
            // could carry ids or tokens.
            log.warn("Sync job failed unexpectedly");
            outcome = SyncOutcome.FAILED;
        }
        switch (outcome) {
            case SYNCED, LOGIN_REQUIRED, REVOKED, REMOVED -> jobs.complete(job.id());
            case UNAVAILABLE -> retryOrGiveUp(job, "unavailable");
            case FAILED -> retryOrGiveUp(job, "failed");
        }
    }

    // A job's attempts counts the failures so far; this one makes attempts + 1.
    private void retryOrGiveUp(SyncJob job, String error) {
        int attempts = job.attempts() + 1;
        Optional<Duration> delay = SyncBackoff.delayAfterFailure(attempts);
        if (delay.isPresent()) {
            jobs.retry(job.id(), attempts, clock.instant().plus(delay.get()), error);
        } else {
            jobs.fail(job.id(), attempts, error);
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    void onReady() {
        if (enabled) {
            onStartup();
        }
    }

    /** Jobs a crashed process left 'running' go back to the queue, then missed syncs are queued. */
    public void onStartup() {
        jobs.resetRunning();
        catchUp();
    }

    /** Queues every connection nobody has tried to sync for a day (a missed webhook). */
    @Scheduled(cron = "0 0 * * * *")
    public void catchUp() {
        Instant now = clock.instant();
        connections
                .dueForCatchUp(now.minus(CATCH_UP_AFTER))
                .forEach(c -> jobs.enqueue(c.userId(), c.id(), now));
    }
}
