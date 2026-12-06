package com.rankedfinance.sync;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The job queue lives in Postgres. Workers are not tied to one user, so ids come from the job. */
@Repository
public class SyncJobRepository {

    private final JdbcClient jdbcClient;

    public SyncJobRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** A burst of webhooks queues one job: the partial unique index lets a second insert no-op. */
    public void enqueue(UUID userId, UUID connectionId, Instant runAfter) {
        jdbcClient
                .sql(
                        """
                        insert into sync_jobs (id, user_id, connection_id, state, run_after)
                        values (:id, :userId, :connectionId, 'queued', :runAfter)
                        on conflict (connection_id) where state = 'queued' do nothing
                        """)
                .param("id", UUID.randomUUID())
                .param("userId", userId)
                .param("connectionId", connectionId)
                .param("runAfter", Timestamp.from(runAfter))
                .update();
    }

    // "for update skip locked" locks the chosen row and makes a concurrent worker skip it and take
    // the next one, so two workers never claim the same job.
    public Optional<SyncJob> claimNext(Instant now) {
        return jdbcClient
                .sql(
                        """
                        update sync_jobs set state = 'running'
                        where id = (
                            select id from sync_jobs
                            where state = 'queued' and run_after <= :now
                            order by run_after
                            for update skip locked
                            limit 1)
                        returning id, user_id, connection_id, attempts
                        """)
                .param("now", Timestamp.from(now))
                .query(
                        (rs, rowNum) ->
                                new SyncJob(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("user_id", UUID.class),
                                        rs.getObject("connection_id", UUID.class),
                                        rs.getInt("attempts")))
                .optional();
    }

    public void complete(UUID jobId) {
        jdbcClient.sql("delete from sync_jobs where id = :id").param("id", jobId).update();
    }

    /**
     * Puts a running job back in the queue. A webhook may have queued another job for the same
     * connection while this one ran, and only one queued job per connection is allowed, so the
     * running row is deleted and re-inserted with "on conflict": when a queued job already exists,
     * that one stays and takes the later of the two start times. One statement, so it's atomic.
     */
    public void retry(UUID jobId, int attempts, Instant runAfter, String error) {
        jdbcClient
                .sql(
                        """
                        with gone as (
                            delete from sync_jobs where id = :id and state = 'running'
                            returning user_id, connection_id, created_at)
                        insert into sync_jobs
                            (id, user_id, connection_id, state, attempts, run_after, last_error,
                             created_at)
                        select :id, user_id, connection_id, 'queued', :attempts, :runAfter, :error,
                               created_at
                        from gone
                        on conflict (connection_id) where state = 'queued'
                        do update set run_after = greatest(sync_jobs.run_after, excluded.run_after)
                        """)
                .param("id", jobId)
                .param("attempts", attempts)
                .param("runAfter", Timestamp.from(runAfter))
                .param("error", error)
                .update();
    }

    public void fail(UUID jobId, int attempts, String error) {
        jdbcClient
                .sql(
                        """
                        update sync_jobs set state = 'failed', attempts = :attempts, last_error = :error
                        where id = :id
                        """)
                .param("id", jobId)
                .param("attempts", attempts)
                .param("error", error)
                .update();
    }

    /**
     * At startup: jobs left 'running' by a crashed process go back to the queue. A connection that
     * already has a queued job keeps just that one (the same delete and re-insert as {@link
     * #retry}). Returns how many jobs were requeued.
     */
    public int resetRunning() {
        return jdbcClient
                .sql(
                        """
                        with gone as (
                            delete from sync_jobs where state = 'running'
                            returning id, user_id, connection_id, attempts, run_after, last_error,
                                      created_at)
                        insert into sync_jobs
                            (id, user_id, connection_id, state, attempts, run_after, last_error,
                             created_at)
                        select id, user_id, connection_id, 'queued', attempts, run_after,
                               last_error, created_at
                        from gone
                        on conflict (connection_id) where state = 'queued' do nothing
                        """)
                .update();
    }
}
