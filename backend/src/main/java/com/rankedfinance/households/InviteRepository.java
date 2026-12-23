package com.rankedfinance.households;

import com.rankedfinance.user.Role;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The {@code invitations} table. Every read and write but {@link #findByTokenHash} runs in the
 * invite's household (row-level security, V38) and names it too.
 */
@Repository
class InviteRepository {

    /** What the token lookup returns: enough to decide whether the invite is open. */
    record Found(
            UUID id,
            UUID householdId,
            Role role,
            Instant expiresAt,
            Instant usedAt,
            Instant revokedAt) {}

    private final JdbcClient jdbcClient;

    InviteRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    void insert(
            UUID id,
            UUID householdId,
            Role role,
            String name,
            byte[] tokenHash,
            UUID createdBy,
            Instant createdAt,
            Instant expiresAt) {
        jdbcClient
                .sql(
                        """
                        insert into invitations
                            (id, household_id, role, name, token_hash, created_by, created_at,
                             expires_at)
                        values (:id, :household, :role, :name, :tokenHash, :createdBy, :createdAt,
                                :expiresAt)
                        """)
                .param("id", id)
                .param("household", householdId)
                .param("role", role.db())
                .param("name", name)
                .param("tokenHash", tokenHash)
                .param("createdBy", createdBy)
                .param("createdAt", Timestamp.from(createdAt))
                .param("expiresAt", Timestamp.from(expiresAt))
                .update();
    }

    /** Open invites (not used, revoked, or expired), oldest first. */
    List<InviteService.PendingInvite> pending(UUID householdId, Instant now) {
        return jdbcClient
                .sql(
                        """
                        select id, role, name, created_at, expires_at from invitations
                        where household_id = :household
                          and used_at is null and revoked_at is null and expires_at > :now
                        order by created_at, id
                        """)
                .param("household", householdId)
                .param("now", Timestamp.from(now))
                .query(
                        (rs, rowNum) ->
                                new InviteService.PendingInvite(
                                        rs.getObject("id", UUID.class),
                                        Role.fromDb(rs.getString("role")),
                                        rs.getString("name"),
                                        rs.getTimestamp("created_at").toInstant(),
                                        rs.getTimestamp("expires_at").toInstant()))
                .list();
    }

    /** Revokes an invite that is still unused; false when there is no such invite. */
    boolean revoke(UUID householdId, UUID id, Instant now) {
        return jdbcClient
                        .sql(
                                """
                                update invitations set revoked_at = :now
                                where id = :id and household_id = :household
                                  and used_at is null and revoked_at is null
                                """)
                        .param("now", Timestamp.from(now))
                        .param("id", id)
                        .param("household", householdId)
                        .update()
                > 0;
    }

    /**
     * Finds an invitation by its token hash with no household set, through V38's definer function.
     */
    Optional<Found> findByTokenHash(byte[] tokenHash) {
        return jdbcClient
                .sql(
                        """
                        select id, household_id, role, expires_at, used_at, revoked_at
                        from invitation_by_token_hash(:tokenHash)
                        """)
                .param("tokenHash", tokenHash)
                .query(
                        (rs, rowNum) ->
                                new Found(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("household_id", UUID.class),
                                        Role.fromDb(rs.getString("role")),
                                        instant(rs.getTimestamp("expires_at")),
                                        instant(rs.getTimestamp("used_at")),
                                        instant(rs.getTimestamp("revoked_at"))))
                .optional();
    }

    /**
     * Marks an open invite used, if its link is still the one with this token hash (a refreshed
     * link replaces it). One statement checks and marks, so of two people finishing at once only
     * one gets {@code true}.
     */
    boolean markUsed(UUID householdId, UUID id, byte[] tokenHash, Instant now) {
        return jdbcClient
                        .sql(
                                """
                                update invitations set used_at = :now
                                where id = :id and household_id = :household
                                  and token_hash = :tokenHash
                                  and used_at is null and revoked_at is null and expires_at > :now
                                """)
                        .param("now", Timestamp.from(now))
                        .param("id", id)
                        .param("household", householdId)
                        .param("tokenHash", tokenHash)
                        .update()
                > 0;
    }

    /**
     * Whether the invite is still open and its link is still the one with this token hash. Run in
     * its household.
     */
    boolean isOpen(UUID householdId, UUID id, byte[] tokenHash, Instant now) {
        return jdbcClient
                .sql(
                        """
                        select exists (
                            select 1 from invitations
                            where id = :id and household_id = :household
                              and token_hash = :tokenHash
                              and used_at is null and revoked_at is null and expires_at > :now)
                        """)
                .param("id", id)
                .param("household", householdId)
                .param("tokenHash", tokenHash)
                .param("now", Timestamp.from(now))
                .query(Boolean.class)
                .single();
    }

    /**
     * Gives an open invite a new token hash and expiry; false when there is no such open invite.
     * The old hash is gone, so the old link no longer finds it. Run in its household.
     */
    boolean replaceToken(
            UUID householdId, UUID id, byte[] tokenHash, Instant now, Instant expiresAt) {
        return jdbcClient
                        .sql(
                                """
                                update invitations
                                set token_hash = :tokenHash, expires_at = :expiresAt
                                where id = :id and household_id = :household
                                  and used_at is null and revoked_at is null and expires_at > :now
                                """)
                        .param("tokenHash", tokenHash)
                        .param("expiresAt", Timestamp.from(expiresAt))
                        .param("id", id)
                        .param("household", householdId)
                        .param("now", Timestamp.from(now))
                        .update()
                > 0;
    }

    /** Who created the invite; empty when that person's account is gone. Run in its household. */
    Optional<UUID> createdBy(UUID householdId, UUID id) {
        return jdbcClient
                .sql(
                        """
                        select created_by from invitations
                        where id = :id and household_id = :household and created_by is not null
                        """)
                .param("id", id)
                .param("household", householdId)
                .query(UUID.class)
                .optional();
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
