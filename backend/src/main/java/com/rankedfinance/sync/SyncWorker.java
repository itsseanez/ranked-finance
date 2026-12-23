package com.rankedfinance.sync;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.user.HouseholdRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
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
 *
 * <p>The worker belongs to no household. It claims the next job of any household, then runs it
 * inside that job's household ({@link HouseholdContext}); the startup and catch-up work loops over
 * the households and runs each one inside its own.
 */
@Component
public class SyncWorker {

    private static final Logger log = LoggerFactory.getLogger(SyncWorker.class);
    private static final Duration CATCH_UP_AFTER = Duration.ofHours(24);

    private final SyncJobRepository jobs;
    private final ConnectionRepository connections;
    private final ConnectionSyncer syncer;
    private final HouseholdRepository households;
    private final Clock clock;
    private final boolean enabled;

    public SyncWorker(
            SyncJobRepository jobs,
            ConnectionRepository connections,
            ConnectionSyncer syncer,
            HouseholdRepository households,
            Clock clock,
            @Value("${app.sync.worker-enabled:true}") boolean enabled) {
        this.jobs = jobs;
        this.connections = connections;
        this.syncer = syncer;
        this.households = households;
        this.clock = clock;
        this.enabled = enabled;
    }

    /** Runs jobs until none is ready. A retried job waits in the queue, so this always ends. */
    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.SECONDS)
    public void drain() {
        Optional<SyncJob> job;
        while ((job = jobs.claimNext(clock.instant())).isPresent()) {
            SyncJob claimed = job.get();
            HouseholdContext.run(claimed.householdId(), () -> run(claimed));
        }
    }

    private void run(SyncJob job) {
        try {
            connections.markSyncAttempt(job.householdId(), job.connectionId(), clock.instant());
        } catch (RuntimeException e) {
            // Only the catch-up timing uses this, so the sync still runs.
            log.warn("Could not record a sync attempt");
        }
        SyncOutcome outcome;
        try {
            outcome = syncer.sync(job.householdId(), job.connectionId());
        } catch (RuntimeException e) {
            // One bad job must not stop the others. Nothing from the exception is logged: it
            // could carry ids or tokens.
            log.warn("Sync job failed unexpectedly");
            outcome = SyncOutcome.FAILED;
        }
        try {
            switch (outcome) {
                case SYNCED, LOGIN_REQUIRED, REVOKED, REMOVED ->
                        jobs.complete(job.householdId(), job.id());
                case UNAVAILABLE -> retryOrGiveUp(job, "unavailable");
                case FAILED -> retryOrGiveUp(job, "failed");
            }
        } catch (RuntimeException e) {
            // The job stays 'running' and goes back to the queue at the next startup; the other
            // jobs still run.
            log.warn("Could not update a sync job");
        }
    }

    // A job's attempts counts the failures so far; this one makes attempts + 1.
    private void retryOrGiveUp(SyncJob job, String error) {
        int attempts = job.attempts() + 1;
        Optional<Duration> delay = SyncBackoff.delayAfterFailure(attempts);
        if (delay.isPresent()) {
            jobs.retry(
                    job.householdId(),
                    job.id(),
                    attempts,
                    clock.instant().plus(delay.get()),
                    error);
        } else {
            jobs.fail(job.householdId(), job.id(), attempts, error);
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    void onReady() {
        if (enabled) {
            onStartup();
        }
    }

    /**
     * Jobs a crashed process left 'running' go back to the queue, then missed syncs are queued. A
     * database error here is logged and swallowed: it must never stop the app from starting.
     */
    public void onStartup() {
        eachHousehold(
                householdId -> jobs.resetRunning(householdId),
                "Could not requeue sync jobs left running");
        catchUp();
    }

    /** Queues every connection nobody has tried to sync for a day (a missed webhook). */
    @Scheduled(cron = "0 0 * * * *")
    public void catchUp() {
        Instant now = clock.instant();
        eachHousehold(
                householdId ->
                        connections
                                .dueForCatchUp(householdId, now.minus(CATCH_UP_AFTER))
                                .forEach(c -> jobs.enqueue(householdId, c.id(), now)),
                "Could not queue catch-up syncs");
    }

    /**
     * Runs {@code work} once per household, inside it. One household's failure is logged (with
     * nothing from the exception: it could carry ids) and never stops the others.
     */
    private void eachHousehold(java.util.function.Consumer<UUID> work, String failure) {
        List<UUID> householdIds;
        try {
            householdIds = households.allIds();
        } catch (RuntimeException e) {
            log.warn(failure);
            return;
        }
        for (UUID householdId : householdIds) {
            try {
                HouseholdContext.run(householdId, () -> work.accept(householdId));
            } catch (RuntimeException e) {
                log.warn(failure);
            }
        }
    }
}
