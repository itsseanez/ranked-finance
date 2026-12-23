package com.rankedfinance.common;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * One lock per household that every transaction writing the household's transactions takes first: a
 * sync, a Review change, the pending cleanup, the backfill, an account merge. Writers of the same
 * household (several people, or a person and a background job) then run one after another instead
 * of locking rows in different orders and deadlocking; different households never wait for each
 * other.
 *
 * <p><b>Every per-household write transaction must call {@link #lock} first, before any row write
 * or row lock</b>, or the Review/sync deadlock comes back. It is re-entrant, so calling it again
 * later in the same transaction is harmless. The one exception to "first": a sync locks its
 * connection row, makes its provider calls, and only then takes this lock, before its first row
 * write, so a slow provider never holds up the household's changes.
 *
 * <p>{@code pg_advisory_xact_lock} is a named mutex in Postgres, released at commit or rollback;
 * the name is a 64-bit hash of the household id. Taking it again in the same transaction returns at
 * once, so a later call (the monthly totals recompute) is harmless.
 */
@Component
public class HouseholdWriteLock {

    private final JdbcClient jdbcClient;

    public HouseholdWriteLock(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Takes the household's lock for the rest of the current transaction, waiting while another
     * transaction holds it. MANDATORY: throws when no transaction is open, since the lock would be
     * released the moment the statement ended.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(UUID householdId) {
        jdbcClient
                .sql("select pg_advisory_xact_lock(hashtextextended(:householdId::text, 0))")
                .param("householdId", householdId)
                .query((rs, rowNum) -> 1)
                .single();
    }

    /**
     * Temporary, for callers still scoped by person: takes the lock of the person's current
     * household, the one the fill trigger (V35) writes their rows to. It is the same lock as {@link
     * #lock}, so both kinds of caller serialize. A person with no household locks on their own id.
     * Each feature task moves its callers to {@link #lock}; the last one deletes this.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForUser(UUID userId) {
        jdbcClient
                .sql(
                        """
                        select pg_advisory_xact_lock(hashtextextended(coalesce(
                            (select current_household_id from users where id = :userId),
                            :userId)::text, 0))
                        """)
                .param("userId", userId)
                .query((rs, rowNum) -> 1)
                .single();
    }
}
