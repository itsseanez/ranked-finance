package com.rankedfinance.sync;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Every method takes the household id first and scopes its SQL to it, except the two lookups that
 * work with no household yet ({@link #householdFor}, {@link #countAll}), which go through narrow
 * database functions (V36).
 */
@Repository
public class ConnectionRepository {

    private static final String SELECT =
            """
            select c.id, c.household_id, c.linked_by_user_id, c.default_visibility, c.provider,
                   c.external_id, c.institution_id, c.institution_name, c.encrypted_credential,
                   c.status, c.sync_cursor, c.last_successful_update, c.disconnect_at,
                   c.new_accounts_available, c.last_sync_attempt_at
            from connections c
            where c.household_id = :householdId
            """;

    /**
     * Which connections a person sees: the ones they linked, and any with a shared account on it. A
     * bank whose accounts are all someone else's private ones stays out of sight, like those
     * accounts.
     */
    private static final String VISIBLE_TO_VIEWER =
            """
             and (c.linked_by_user_id = :viewerId
                  or exists (select 1 from accounts a
                             where a.connection_id = c.id and a.household_id = c.household_id
                               and a.visibility = 'shared'))
            """;

    private static final RowMapper<Connection> ROW_MAPPER =
            (rs, rowNum) ->
                    new Connection(
                            rs.getObject("id", UUID.class),
                            rs.getObject("household_id", UUID.class),
                            rs.getObject("linked_by_user_id", UUID.class),
                            rs.getString("default_visibility"),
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

    /** A connection whose new accounts are shared, with no logo. */
    public UUID insert(
            UUID householdId,
            UUID linkedByUserId,
            String provider,
            String externalId,
            String institutionId,
            String institutionName,
            byte[] encryptedCredential) {
        return insert(
                householdId,
                linkedByUserId,
                provider,
                externalId,
                institutionId,
                institutionName,
                null,
                encryptedCredential,
                com.rankedfinance.common.Visibility.SHARED);
    }

    /**
     * {@code institutionLogo} is the bank's logo as PNG bytes, or null. {@code defaultVisibility}
     * is what its accounts get ("shared" or "private").
     */
    public UUID insert(
            UUID householdId,
            UUID linkedByUserId,
            String provider,
            String externalId,
            String institutionId,
            String institutionName,
            byte[] institutionLogo,
            byte[] encryptedCredential,
            String defaultVisibility) {
        UUID id = UUID.randomUUID();
        jdbcClient
                .sql(
                        """
                        insert into connections (id, household_id, linked_by_user_id, provider,
                                                 external_id, institution_id, institution_name,
                                                 institution_logo, encrypted_credential,
                                                 default_visibility)
                        values (:id, :householdId, :linkedBy, :provider, :externalId,
                                :institutionId, :institutionName, :logo, :credential,
                                :visibility)
                        """)
                .param("id", id)
                .param("householdId", householdId)
                .param("linkedBy", linkedByUserId)
                .param("provider", provider)
                .param("externalId", externalId)
                .param("institutionId", institutionId)
                .param("institutionName", institutionName)
                // A typed null: Postgres can't infer bytea from an untyped one.
                .param("logo", institutionLogo, java.sql.Types.BINARY)
                .param("credential", encryptedCredential)
                .param("visibility", defaultVisibility)
                .update();
        return id;
    }

    /**
     * The household a provider's connection belongs to, for a webhook, which arrives with no
     * household. It goes through {@code household_for_connection} (V36), which sees every
     * household's connections and returns only the household id.
     */
    public Optional<UUID> householdFor(String provider, String externalId) {
        return jdbcClient
                .sql(
                        """
                        select h.id from household_for_connection(:provider, :externalId) as h(id)
                        where h.id is not null
                        """)
                .param("provider", provider)
                .param("externalId", externalId)
                .query(UUID.class)
                .optional();
    }

    /** The bank's logo for a connection the person sees that isn't removed, when it has one. */
    public Optional<byte[]> logo(UUID householdId, UUID viewerId, UUID connectionId) {
        return jdbcClient
                .sql(
                        """
                        select c.institution_logo from connections c
                        where c.household_id = :householdId and c.id = :id
                          and c.status <> 'removed' and c.institution_logo is not null
                        """
                                + VISIBLE_TO_VIEWER)
                .param("householdId", householdId)
                .param("viewerId", viewerId)
                .param("id", connectionId)
                .query((rs, rowNum) -> rs.getBytes("institution_logo"))
                .optional();
    }

    /** Every connection of the household, whoever sees it. */
    public List<Connection> findAll(UUID householdId) {
        return jdbcClient
                .sql(SELECT + " order by c.created_at, c.id")
                .param("householdId", householdId)
                .query(ROW_MAPPER)
                .list();
    }

    /** The household's connections this person sees. */
    public List<Connection> findVisible(UUID householdId, UUID viewerId) {
        return jdbcClient
                .sql(SELECT + VISIBLE_TO_VIEWER + " order by c.created_at, c.id")
                .param("householdId", householdId)
                .param("viewerId", viewerId)
                .query(ROW_MAPPER)
                .list();
    }

    public Optional<Connection> findById(UUID householdId, UUID id) {
        return jdbcClient
                .sql(SELECT + " and c.id = :id")
                .param("householdId", householdId)
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    /** One connection, when this person sees it. */
    public Optional<Connection> findVisibleById(UUID householdId, UUID viewerId, UUID id) {
        return jdbcClient
                .sql(SELECT + " and c.id = :id" + VISIBLE_TO_VIEWER)
                .param("householdId", householdId)
                .param("viewerId", viewerId)
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    /** A connection by the provider's own id for it (a webhook's), within the household. */
    public Optional<Connection> findByExternalId(
            UUID householdId, String provider, String externalId) {
        return jdbcClient
                .sql(SELECT + " and c.provider = :provider and c.external_id = :externalId")
                .param("householdId", householdId)
                .param("provider", provider)
                .param("externalId", externalId)
                .query(ROW_MAPPER)
                .optional();
    }

    // "for no key update" locks the row until the surrounding transaction ends, so two syncs of the
    // same connection queue up instead of running at once. It is the weaker row lock on purpose: it
    // still blocks another sync, but not an insert that only references the row (a webhook queueing
    // a sync job), so webhooks answer straight away while a sync runs.
    public Optional<Connection> lockForSync(UUID householdId, UUID id) {
        return jdbcClient
                .sql(SELECT + " and c.id = :id for no key update")
                .param("householdId", householdId)
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    /** A null update time is stored as unknown. */
    public void saveSyncResult(
            UUID householdId, UUID id, String cursor, Instant lastSuccessfulUpdate) {
        jdbcClient
                .sql(
                        """
                        update connections
                        set sync_cursor = :cursor, last_successful_update = :updated,
                            status = 'active'
                        where id = :id and household_id = :householdId
                        """)
                .param("id", id)
                .param("householdId", householdId)
                .param("cursor", cursor)
                .param(
                        "updated",
                        lastSuccessfulUpdate == null ? null : Timestamp.from(lastSuccessfulUpdate))
                .update();
    }

    /**
     * Makes {@code toUserId} the linker of every connection {@code fromUserId} linked in the
     * household, when the first person leaves or is removed: the banks stay with the household, and
     * the accounts a later sync brings in get an owner who is still in it.
     */
    public void reassignLinker(UUID householdId, UUID fromUserId, UUID toUserId) {
        jdbcClient
                .sql(
                        """
                        update connections set linked_by_user_id = :to
                        where household_id = :householdId and linked_by_user_id = :from
                        """)
                .param("to", toUserId)
                .param("householdId", householdId)
                .param("from", fromUserId)
                .update();
    }

    /**
     * Like {@link #reassignLinker}, for someone leaving or removed: only the banks that still have
     * a shared account in the household. A bank with none (its accounts were their private ones,
     * now moved to another of their households) stays theirs, so the household never sees the
     * accounts it brings in later (ConnectionSyncer adds none while its linker isn't a member).
     */
    public void reassignLinkerOfShared(UUID householdId, UUID fromUserId, UUID toUserId) {
        jdbcClient
                .sql(
                        """
                        update connections c set linked_by_user_id = :to
                        where c.household_id = :householdId and c.linked_by_user_id = :from
                          and exists (
                            select 1 from accounts a
                            where a.connection_id = c.id and a.household_id = :householdId
                              and a.visibility = 'shared')
                        """)
                .param("to", toUserId)
                .param("householdId", householdId)
                .param("from", fromUserId)
                .update();
    }

    public void setStatus(UUID householdId, UUID id, String status) {
        jdbcClient
                .sql(
                        """
                        update connections set status = :status
                        where id = :id and household_id = :householdId
                        """)
                .param("id", id)
                .param("householdId", householdId)
                .param("status", status)
                .update();
    }

    public void setDisconnectAt(UUID householdId, UUID id, Instant disconnectAt) {
        jdbcClient
                .sql(
                        """
                        update connections set disconnect_at = :at
                        where id = :id and household_id = :householdId
                        """)
                .param("id", id)
                .param("householdId", householdId)
                .param("at", disconnectAt == null ? null : Timestamp.from(disconnectAt))
                .update();
    }

    public void setNewAccountsAvailable(UUID householdId, UUID id, boolean available) {
        jdbcClient
                .sql(
                        """
                        update connections set new_accounts_available = :available
                        where id = :id and household_id = :householdId
                        """)
                .param("id", id)
                .param("householdId", householdId)
                .param("available", available)
                .update();
    }

    /** What the connection's next new accounts get ("shared" or "private"). */
    public void setDefaultVisibility(UUID householdId, UUID id, String visibility) {
        jdbcClient
                .sql(
                        """
                        update connections set default_visibility = :visibility
                        where id = :id and household_id = :householdId
                        """)
                .param("id", id)
                .param("householdId", householdId)
                .param("visibility", visibility)
                .update();
    }

    public void markSyncAttempt(UUID householdId, UUID id, Instant attemptedAt) {
        jdbcClient
                .sql(
                        """
                        update connections set last_sync_attempt_at = :at
                        where id = :id and household_id = :householdId
                        """)
                .param("id", id)
                .param("householdId", householdId)
                .param("at", Timestamp.from(attemptedAt))
                .update();
    }

    /**
     * Every connection on the server, every household's and removed ones included: Plaid's Trial
     * plan limits the server's lifetime connections. Counted by {@code connection_count} (V36), so
     * it still sees every household once row-level security is on.
     */
    public int countAll(String provider) {
        return jdbcClient
                .sql("select connection_count(:provider)")
                .param("provider", provider)
                .query(Integer.class)
                .single();
    }

    /** The household's connections due for the daily catch-up. */
    public List<Connection> dueForCatchUp(UUID householdId, Instant attemptedBefore) {
        return jdbcClient
                .sql(
                        SELECT
                                + """
                                 and c.status in ('active', 'needs_reconnect')
                                 and (c.last_sync_attempt_at is null
                                      or c.last_sync_attempt_at < :cutoff)
                                 order by c.created_at, c.id
                                """)
                .param("householdId", householdId)
                .param("cutoff", Timestamp.from(attemptedBefore))
                .query(ROW_MAPPER)
                .list();
    }
}
