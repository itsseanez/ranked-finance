package com.rankedfinance.categories;

import com.rankedfinance.categories.TransferMatcher.Pair;
import com.rankedfinance.common.Visibility;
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

/**
 * Stored transfer suggestions. Every query is scoped to the household. Matching sees every account
 * of the household, private ones included; what a person is shown, or may answer, is only a
 * suggestion whose two halves they both see, so one that touches a private account belongs to that
 * account's owner.
 */
@Repository
public class TransferSuggestionRepository {

    /**
     * The household's suggestions (alias {@code s}) whose outflow and inflow are both visible to
     * {@code :viewerId}. Callers prepend a select and append {@code and} conditions.
     */
    static final String VISIBLE_SUGGESTIONS =
            """
             from transfer_suggestions s
            join transactions o on o.id = s.out_transaction_id
            join accounts oa on oa.id = o.account_id
            join transactions i on i.id = s.in_transaction_id
            join accounts ia on ia.id = i.account_id
            where s.household_id = :householdId
            """
                    + " and "
                    + Visibility.visibleToViewer("oa")
                    + " and "
                    + Visibility.visibleToViewer("ia");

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
    public void saveOpen(UUID householdId, List<Pair> pairs) {
        if (pairs.isEmpty()) {
            return;
        }
        SqlParameterSource[] batch =
                pairs.stream()
                        .map(
                                pair ->
                                        new MapSqlParameterSource()
                                                .addValue("id", UUID.randomUUID())
                                                .addValue("householdId", householdId)
                                                .addValue("outId", pair.outId())
                                                .addValue("inId", pair.inId()))
                        .toArray(SqlParameterSource[]::new);
        batchJdbc.batchUpdate(
                """
                insert into transfer_suggestions
                  (id, household_id, out_transaction_id, in_transaction_id, state)
                select :id, :householdId, o.id, i.id, 'open'
                from transactions o, transactions i
                where o.id = :outId and o.household_id = :householdId
                  and i.id = :inId and i.household_id = :householdId
                on conflict (out_transaction_id, in_transaction_id) do nothing
                """,
                batch);
    }

    private static final String COLUMNS = "select s.id, s.out_transaction_id, s.in_transaction_id";

    private static TransferSuggestion suggestion(java.sql.ResultSet rs, int rowNum)
            throws java.sql.SQLException {
        return new TransferSuggestion(
                rs.getObject("id", UUID.class),
                rs.getObject("out_transaction_id", UUID.class),
                rs.getObject("in_transaction_id", UUID.class));
    }

    /** Every open suggestion of the household, whoever may see it (for jobs and tests). */
    public List<TransferSuggestion> open(UUID householdId) {
        return jdbcClient
                .sql(
                        COLUMNS
                                + """
                                 from transfer_suggestions s
                                where s.household_id = :householdId and s.state = 'open'
                                order by s.created_at, s.id
                                """)
                .param("householdId", householdId)
                .query(TransferSuggestionRepository::suggestion)
                .list();
    }

    /** An outflow with open suggestions, with the date it was read with (for the page cursor). */
    public record Outflow(UUID id, LocalDate date) {}

    /**
     * One page of the outflows that have open suggestions the viewer sees, newest first,
     * keyset-paginated by the outflow's {@code (date desc, id desc)}. The before pair is the last
     * outflow of the previous page, or null for the first page.
     */
    public List<Outflow> openOutflows(
            UUID householdId, UUID viewerId, LocalDate beforeDate, UUID beforeId, int limit) {
        boolean paged = beforeDate != null;
        var spec =
                jdbcClient
                        .sql(
                                """
                                select t.id, t.date from transactions t
                                where t.household_id = :householdId
                                  and exists (
                                    select 1
                                """
                                        + VISIBLE_SUGGESTIONS
                                        + " and s.state = 'open' and s.out_transaction_id = t.id)"
                                        + (paged
                                                ? " and (t.date, t.id) < (:beforeDate, :beforeId)"
                                                : "")
                                        + " order by t.date desc, t.id desc limit :limit")
                        .param("householdId", householdId)
                        .param("viewerId", viewerId)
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

    /** The open suggestions the viewer sees whose outflow is one of these. */
    public List<TransferSuggestion> openForOutflows(
            UUID householdId, UUID viewerId, Collection<UUID> outIds) {
        if (outIds.isEmpty()) {
            return List.of();
        }
        return jdbcClient
                .sql(
                        COLUMNS
                                + VISIBLE_SUGGESTIONS
                                + """
                                 and s.state = 'open' and s.out_transaction_id = any(:outIds)
                                order by s.created_at, s.id
                                """)
                .param("householdId", householdId)
                .param("viewerId", viewerId)
                .param("outIds", new SqlArrayValue("uuid", outIds.toArray()))
                .query(TransferSuggestionRepository::suggestion)
                .list();
    }

    /** The suggestion if it is the household's, still open, and the viewer sees both halves. */
    public Optional<TransferSuggestion> findOpen(UUID householdId, UUID viewerId, UUID id) {
        return jdbcClient
                .sql(COLUMNS + VISIBLE_SUGGESTIONS + " and s.id = :id and s.state = 'open'")
                .param("householdId", householdId)
                .param("viewerId", viewerId)
                .param("id", id)
                .query(TransferSuggestionRepository::suggestion)
                .optional();
    }

    /** Whether the household has a suggestion with this id, in any state, that the viewer sees. */
    public boolean exists(UUID householdId, UUID viewerId, UUID id) {
        return jdbcClient
                .sql("select exists (select 1" + VISIBLE_SUGGESTIONS + " and s.id = :id)")
                .param("householdId", householdId)
                .param("viewerId", viewerId)
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    /**
     * Marks an open suggestion dismissed. Returns false when it isn't the household's open one.
     * Callers check first that the viewer may answer it.
     */
    public boolean dismiss(UUID householdId, UUID id) {
        return jdbcClient
                        .sql(
                                """
                                update transfer_suggestions set state = 'dismissed'
                                where household_id = :householdId and id = :id and state = 'open'
                                """)
                        .param("householdId", householdId)
                        .param("id", id)
                        .update()
                > 0;
    }

    public void deleteOpenInvolving(UUID householdId, UUID transactionId) {
        jdbcClient
                .sql(
                        """
                        delete from transfer_suggestions
                        where household_id = :householdId and state = 'open'
                          and (out_transaction_id = :tx or in_transaction_id = :tx)
                        """)
                .param("householdId", householdId)
                .param("tx", transactionId)
                .update();
    }

    /** Drops open suggestions that involve any of these rows (dismissed ones stay). */
    public void deleteOpenInvolving(UUID householdId, Collection<UUID> transactionIds) {
        if (transactionIds.isEmpty()) {
            return;
        }
        jdbcClient
                .sql(
                        """
                        delete from transfer_suggestions
                        where household_id = :householdId and state = 'open'
                          and (out_transaction_id = any(:ids) or in_transaction_id = any(:ids))
                        """)
                .param("householdId", householdId)
                // One array parameter, so a large first sync never exceeds the driver's limit.
                .param("ids", new SqlArrayValue("uuid", transactionIds.toArray()))
                .update();
    }
}
