package com.rankedfinance.sync;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The job queue lives in Postgres. Each job carries its household; the worker claims the next one
 * from any household ({@link #claimNext}, through a narrow database function), then does everything
 * else inside that household.
 */
@Repository
public class SyncJobRepository {

    private final JdbcClient jdbcClient;

    public SyncJobRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** A burst of webhooks queues one job: the partial unique index lets a second insert no-op. */
    public void enqueue(UUID householdId, UUID connectionId, Instant runAfter) {
        jdbcClient
                .sql(
                        """
                        insert into sync_jobs (id, household_id, connection_id, state, run_after)
                        select :id, c.household_id, c.id, 'queued', :runAfter
                        from connections c
                        where c.id = :connectionId and c.household_id = :householdId
                        on conflict (connection_id) where state = 'queued' do nothing
                        """)
                .param("id", UUID.randomUUID())
                .param("householdId", householdId)
                .param("connectionId", connectionId)
                .param("runAfter", Timestamp.from(runAfter))
                .update();
    }

    /**
     * Claims the next ready job of any household. The worker starts with no household, so this goes
     * through {@code claim_next_sync_job} (V36), which keeps the "for update skip locked" claim:
     * two workers never take the same job.
     */
    public Optional<SyncJob> claimNext(Instant now) {
        return jdbcClient
                .sql(
                        "select id, household_id, connection_id, attempts from claim_next_sync_job(:now)")
                .param("now", Timestamp.from(now))
                .query(
                        (rs, rowNum) ->
                                new SyncJob(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("household_id", UUID.class),
                                        rs.getObject("connection_id", UUID.class),
                                        rs.getInt("attempts")))
                .optional();
    }

    public void complete(UUID householdId, UUID jobId) {
        jdbcClient
                .sql("delete from sync_jobs where id = :id and household_id = :householdId")
                .param("id", jobId)
                .param("householdId", householdId)
                .update();
    }

    /**
     * Puts a running job back in the queue. A webhook may have queued another job for the same
     * connection while this one ran, and only one queued job per connection is allowed, so the
     * running row is deleted and re-inserted with "on conflict": when a queued job already exists,
     * that one stays and takes the later of the two start times. One statement, so it's atomic.
     */
    public void retry(UUID householdId, UUID jobId, int attempts, Instant runAfter, String error) {
        jdbcClient
                .sql(
                        """
                        with gone as (
                            delete from sync_jobs
                            where id = :id and household_id = :householdId and state = 'running'
                            returning household_id, connection_id, created_at)
                        insert into sync_jobs
                            (id, household_id, connection_id, state, attempts, run_after,
                             last_error, created_at)
                        select :id, household_id, connection_id, 'queued', :attempts, :runAfter,
                               :error, created_at
                        from gone
                        on conflict (connection_id) where state = 'queued'
                        do update set run_after = greatest(sync_jobs.run_after, excluded.run_after)
                        """)
                .param("id", jobId)
                .param("householdId", householdId)
                .param("attempts", attempts)
                .param("runAfter", Timestamp.from(runAfter))
                .param("error", error)
                .update();
    }

    public void fail(UUID householdId, UUID jobId, int attempts, String error) {
        jdbcClient
                .sql(
                        """
                        update sync_jobs set state = 'failed', attempts = :attempts, last_error = :error
                        where id = :id and household_id = :householdId
                        """)
                .param("id", jobId)
                .param("householdId", householdId)
                .param("attempts", attempts)
                .param("error", error)
                .update();
    }

    /**
     * At startup, for one household: jobs left 'running' by a crashed process go back to the queue.
     * A connection that already has a queued job keeps just that one (the same delete and re-insert
     * as {@link #retry}). Returns how many jobs were requeued.
     */
    public int resetRunning(UUID householdId) {
        return jdbcClient
                .sql(
                        """
                        with gone as (
                            delete from sync_jobs
                            where household_id = :householdId and state = 'running'
                            returning id, household_id, connection_id, attempts, run_after,
                                      last_error, created_at)
                        insert into sync_jobs
                            (id, household_id, connection_id, state, attempts, run_after,
                             last_error, created_at)
                        select id, household_id, connection_id, 'queued', attempts, run_after,
                               last_error, created_at
                        from gone
                        on conflict (connection_id) where state = 'queued' do nothing
                        """)
                .param("householdId", householdId)
                .update();
    }
}
