package com.rankedfinance.categories;

import com.rankedfinance.categories.TransferMatcher.Pair;
import java.sql.Date;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

/** Stored transfer suggestions. Every query is scoped to the user. */
@Repository
public class TransferSuggestionRepository {

    private final JdbcClient jdbcClient;
    private final NamedParameterJdbcTemplate batchJdbc;

    public TransferSuggestionRepository(
            JdbcClient jdbcClient, NamedParameterJdbcTemplate batchJdbc) {
        this.jdbcClient = jdbcClient;
        this.batchJdbc = batchJdbc;
    }

    /**
     * Saves each pair as an open suggestion in one batch, skipping pairs already stored (open or
     * dismissed, so a dismissed pair is never proposed again). The unique key on the pair makes the
     * skip safe even if two syncs race.
     */
    public void saveOpen(UUID userId, List<Pair> pairs) {
        if (pairs.isEmpty()) {
            return;
        }
        SqlParameterSource[] batch =
                pairs.stream()
                        .map(
                                pair ->
                                        new MapSqlParameterSource()
                                                .addValue("id", UUID.randomUUID())
                                                .addValue("userId", userId)
                                                .addValue("outId", pair.outId())
                                                .addValue("inId", pair.inId()))
                        .toArray(SqlParameterSource[]::new);
        batchJdbc.batchUpdate(
                """
                insert into transfer_suggestions
                  (id, user_id, out_transaction_id, in_transaction_id, state)
                select :id, :userId, o.id, i.id, 'open'
                from transactions o, transactions i
                where o.id = :outId and o.user_id = :userId
                  and i.id = :inId and i.user_id = :userId
                on conflict (out_transaction_id, in_transaction_id) do nothing
                """,
                batch);
    }

    public List<TransferSuggestion> open(UUID userId) {
        return jdbcClient
                .sql(
                        """
                        select id, out_transaction_id, in_transaction_id
                        from transfer_suggestions
                        where user_id = :userId and state = 'open'
                        order by created_at, id
                        """)
                .param("userId", userId)
                .query(
                        (rs, rowNum) ->
                                new TransferSuggestion(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("out_transaction_id", UUID.class),
                                        rs.getObject("in_transaction_id", UUID.class)))
                .list();
    }

    /** An outflow with open suggestions, with the date it was read with (for the page cursor). */
    public record Outflow(UUID id, LocalDate date) {}

    /**
     * One page of the outflows that have open suggestions, newest first, keyset-paginated by the
     * outflow's {@code (date desc, id desc)}. The before pair is the last outflow of the previous
     * page, or null for the first page.
     */
    public List<Outflow> openOutflows(UUID userId, LocalDate beforeDate, UUID beforeId, int limit) {
        boolean paged = beforeDate != null;
        var spec =
                jdbcClient
                        .sql(
                                """
                                select t.id, t.date from transactions t
                                where t.user_id = :userId
                                  and exists (
                                    select 1 from transfer_suggestions s
                                    where s.user_id = :userId and s.state = 'open'
                                      and s.out_transaction_id = t.id)
                                """
                                        + (paged
                                                ? " and (t.date, t.id) < (:beforeDate, :beforeId)"
                                                : "")
                                        + " order by t.date desc, t.id desc limit :limit")
                        .param("userId", userId)
                        .param("limit", limit);
        if (paged) {
            spec = spec.param("beforeDate", Date.valueOf(beforeDate)).param("beforeId", beforeId);
        }
        return spec.query(
                        (rs, rowNum) ->
                                new Outflow(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("date", LocalDate.class)))
                .list();
    }

    /** The open suggestions whose outflow is one of these. */
    public List<TransferSuggestion> openForOutflows(UUID userId, Collection<UUID> outIds) {
        if (outIds.isEmpty()) {
            return List.of();
        }
        return jdbcClient
                .sql(
                        """
                        select id, out_transaction_id, in_transaction_id
                        from transfer_suggestions
                        where user_id = :userId and state = 'open'
                          and out_transaction_id = any(:outIds)
                        order by created_at, id
                        """)
                .param("userId", userId)
                .param("outIds", new SqlArrayValue("uuid", outIds.toArray()))
                .query(
                        (rs, rowNum) ->
                                new TransferSuggestion(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("out_transaction_id", UUID.class),
                                        rs.getObject("in_transaction_id", UUID.class)))
                .list();
    }

    /** The suggestion if it is the user's and still open. */
    public Optional<TransferSuggestion> findOpen(UUID userId, UUID id) {
        return jdbcClient
                .sql(
                        """
                        select id, out_transaction_id, in_transaction_id
                        from transfer_suggestions
                        where user_id = :userId and id = :id and state = 'open'
                        """)
                .param("userId", userId)
                .param("id", id)
                .query(
                        (rs, rowNum) ->
                                new TransferSuggestion(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("out_transaction_id", UUID.class),
                                        rs.getObject("in_transaction_id", UUID.class)))
                .optional();
    }

    /** Whether the user has a suggestion with this id, in any state. */
    public boolean exists(UUID userId, UUID id) {
        return jdbcClient
                .sql(
                        "select exists (select 1 from transfer_suggestions where user_id = :userId and id = :id)")
                .param("userId", userId)
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    /** Marks an open suggestion dismissed. Returns false when it isn't the user's open one. */
    public boolean dismiss(UUID userId, UUID id) {
        return jdbcClient
                        .sql(
                                """
                                update transfer_suggestions set state = 'dismissed'
                                where user_id = :userId and id = :id and state = 'open'
                                """)
                        .param("userId", userId)
                        .param("id", id)
                        .update()
                > 0;
    }

    public void deleteOpenInvolving(UUID userId, UUID transactionId) {
        jdbcClient
                .sql(
                        """
                        delete from transfer_suggestions
                        where user_id = :userId and state = 'open'
                          and (out_transaction_id = :tx or in_transaction_id = :tx)
                        """)
                .param("userId", userId)
                .param("tx", transactionId)
                .update();
    }

    /** Drops open suggestions that involve any of these rows (dismissed ones stay). */
    public void deleteOpenInvolving(UUID userId, java.util.Collection<UUID> transactionIds) {
        if (transactionIds.isEmpty()) {
            return;
        }
        jdbcClient
                .sql(
                        """
                        delete from transfer_suggestions
                        where user_id = :userId and state = 'open'
                          and (out_transaction_id = any(:ids) or in_transaction_id = any(:ids))
                        """)
                .param("userId", userId)
                // One array parameter, so a large first sync never exceeds the driver's limit.
                .param("ids", new SqlArrayValue("uuid", transactionIds.toArray()))
                .update();
    }
}
