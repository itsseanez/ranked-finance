package com.rankedfinance.common;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * One lock per user that every transaction writing the user's transactions takes first: a sync, a
 * Review change, the pending cleanup, the backfill, an account merge. Writers of the same user then
 * run one after another instead of locking rows in different orders and deadlocking; different
 * users never wait for each other.
 *
 * <p><b>Every per-user write transaction must call {@link #lock} first, before any row write or row
 * lock</b>, or the Review/sync deadlock comes back. It is re-entrant, so calling it again later in
 * the same transaction is harmless. The one exception to "first": a sync locks its connection row,
 * makes its provider calls, and only then takes this lock, before its first row write, so a slow
 * provider never holds up the owner's changes.
 *
 * <p>{@code pg_advisory_xact_lock} is a named mutex in Postgres, released at commit or rollback;
 * the name is a 64-bit hash of the user id. Taking it again in the same transaction returns at
 * once, so a later call (the monthly totals recompute) is harmless.
 */
@Component
public class UserWriteLock {

    private final JdbcClient jdbcClient;

    public UserWriteLock(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Takes the user's lock for the rest of the current transaction, waiting while another
     * transaction holds it. MANDATORY: throws when no transaction is open, since the lock would be
     * released the moment the statement ended.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(UUID userId) {
        jdbcClient
                .sql("select pg_advisory_xact_lock(hashtextextended(:userId::text, 0))")
                .param("userId", userId)
                .query((rs, rowNum) -> 1)
                .single();
    }
}
