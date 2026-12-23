package com.rankedfinance.sync;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Every method takes the user id first and scopes its SQL to it, except the two noted below. */
@Repository
public class ConnectionRepository {

    private static final String SELECT =
            """
            select id, linked_by_user_id, provider, external_id, institution_id, institution_name,
                   encrypted_credential, status, sync_cursor, last_successful_update, disconnect_at,
                   new_accounts_available, last_sync_attempt_at
            from connections
            """;

    private static final RowMapper<Connection> ROW_MAPPER =
            (rs, rowNum) ->
                    new Connection(
                            rs.getObject("id", UUID.class),
                            rs.getObject("linked_by_user_id", UUID.class),
                            rs.getString("provider"),
                            rs.getString("external_id"),
                            rs.getString("institution_id"),
                            rs.getString("institution_name"),
                            rs.getBytes("encrypted_credential"),
                            rs.getString("status"),
                            rs.getString("sync_cursor"),
                            instant(rs.getTimestamp("last_successful_update")),
                            instant(rs.getTimestamp("disconnect_at")),
                            rs.getBoolean("new_accounts_available"),
                            instant(rs.getTimestamp("last_sync_attempt_at")));

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private final JdbcClient jdbcClient;

    public ConnectionRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public UUID insert(
            UUID userId,
            String provider,
            String externalId,
            String institutionId,
            String institutionName,
            byte[] encryptedCredential) {
        return insert(
                userId,
                provider,
                externalId,
                institutionId,
                institutionName,
                null,
                encryptedCredential);
    }

    /** {@code institutionLogo} is the bank's logo as PNG bytes, or null. */
    public UUID insert(
            UUID userId,
            String provider,
            String externalId,
            String institutionId,
            String institutionName,
            byte[] institutionLogo,
            byte[] encryptedCredential) {
        UUID id = UUID.randomUUID();
        jdbcClient
                .sql(
                        """
                        insert into connections (id, linked_by_user_id, provider, external_id, institution_id,
                                                 institution_name, institution_logo,
                                                 encrypted_credential)
                        values (:id, :userId, :provider, :externalId, :institutionId,
                                :institutionName, :logo, :credential)
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("provider", provider)
                .param("externalId", externalId)
                .param("institutionId", institutionId)
                .param("institutionName", institutionName)
                // A typed null: Postgres can't infer bytea from an untyped one.
                .param("logo", institutionLogo, java.sql.Types.BINARY)
                .param("credential", encryptedCredential)
                .update();
        return id;
    }

    /** The bank's logo for a connection that isn't removed, when it has one. */
    public Optional<byte[]> logo(UUID userId, UUID connectionId) {
        return jdbcClient
                .sql(
                        """
                        select institution_logo from connections
                        where id = :id and linked_by_user_id = :userId and status <> 'removed'
                          and institution_logo is not null
                        """)
                .param("id", connectionId)
                .param("userId", userId)
                .query((rs, rowNum) -> rs.getBytes("institution_logo"))
                .optional();
    }

    public List<Connection> findAll(UUID userId) {
        return jdbcClient
                .sql(SELECT + " where linked_by_user_id = :userId order by created_at, id")
                .param("userId", userId)
                .query(ROW_MAPPER)
                .list();
    }

    public Optional<Connection> findById(UUID userId, UUID id) {
        return jdbcClient
                .sql(SELECT + " where linked_by_user_id = :userId and id = :id")
                .param("userId", userId)
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    /** No user id on purpose: a webhook carries only the provider's own id for the connection. */
    public Optional<Connection> findByExternalId(String provider, String externalId) {
        return jdbcClient
                .sql(SELECT + " where provider = :provider and external_id = :externalId")
                .param("provider", provider)
                .param("externalId", externalId)
                .query(ROW_MAPPER)
                .optional();
    }

    // "for no key update" locks the row until the surrounding transaction ends, so two syncs of the
    // same connection queue up instead of running at once. It is the weaker row lock on purpose: it
    // still blocks another sync, but not an insert that only references the row (a webhook queueing
    // a sync job), so webhooks answer straight away while a sync runs.
    public Optional<Connection> lockForSync(UUID userId, UUID id) {
        return jdbcClient
                .sql(SELECT + " where linked_by_user_id = :userId and id = :id for no key update")
                .param("userId", userId)
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    /** A null update time is stored as unknown. */
    public void saveSyncResult(UUID userId, UUID id, String cursor, Instant lastSuccessfulUpdate) {
        jdbcClient
                .sql(
                        """
                        update connections
                        set sync_cursor = :cursor, last_successful_update = :updated,
                            status = 'active'
                        where id = :id and linked_by_user_id = :userId
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("cursor", cursor)
                .param(
                        "updated",
                        lastSuccessfulUpdate == null ? null : Timestamp.from(lastSuccessfulUpdate))
                .update();
    }

    public void setStatus(UUID userId, UUID id, String status) {
        jdbcClient
                .sql(
                        "update connections set status = :status where id = :id and linked_by_user_id = :userId")
                .param("id", id)
                .param("userId", userId)
                .param("status", status)
                .update();
    }

    public void setDisconnectAt(UUID userId, UUID id, Instant disconnectAt) {
        jdbcClient
                .sql(
                        "update connections set disconnect_at = :at where id = :id and linked_by_user_id = :userId")
                .param("id", id)
                .param("userId", userId)
                .param("at", disconnectAt == null ? null : Timestamp.from(disconnectAt))
                .update();
    }

    public void setNewAccountsAvailable(UUID userId, UUID id, boolean available) {
        jdbcClient
                .sql(
                        """
                        update connections set new_accounts_available = :available
                        where id = :id and linked_by_user_id = :userId
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("available", available)
                .update();
    }

    public void markSyncAttempt(UUID userId, UUID id, Instant attemptedAt) {
        jdbcClient
                .sql(
                        """
                        update connections set last_sync_attempt_at = :at
                        where id = :id and linked_by_user_id = :userId
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("at", Timestamp.from(attemptedAt))
                .update();
    }

    /** Every row counts, removed ones included: Plaid's Trial plan limits lifetime connections. */
    public int countAll(UUID userId, String provider) {
        return jdbcClient
                .sql(
                        "select count(*) from connections where linked_by_user_id = :userId and provider = :provider")
                .param("userId", userId)
                .param("provider", provider)
                .query(Integer.class)
                .single();
    }

    /** Across all users, for the daily catch-up job. */
    public List<Connection> dueForCatchUp(Instant attemptedBefore) {
        return jdbcClient
                .sql(
                        SELECT
                                + """
                                 where status in ('active', 'needs_reconnect')
                                   and (last_sync_attempt_at is null or last_sync_attempt_at < :cutoff)
                                 order by created_at, id
                                """)
                .param("cutoff", Timestamp.from(attemptedBefore))
                .query(ROW_MAPPER)
                .list();
    }
}
