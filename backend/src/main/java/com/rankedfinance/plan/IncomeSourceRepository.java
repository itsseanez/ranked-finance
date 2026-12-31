package com.rankedfinance.plan;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The household's income sources, and the deposit patterns it said aren't income. Every query is
 * scoped to the household.
 */
@Repository
public class IncomeSourceRepository {

    private static final RowMapper<IncomeSource> SOURCE =
            (rs, rowNum) ->
                    new IncomeSource(
                            rs.getObject("id", UUID.class),
                            new IncomeSource.Details(
                                    rs.getString("name"),
                                    IncomeType.of(rs.getString("type")),
                                    PaySchedule.of(rs.getString("schedule")),
                                    rs.getBigDecimal("planned_amount"),
                                    rs.getBigDecimal("range_low"),
                                    rs.getBigDecimal("range_high"),
                                    rs.getBigDecimal("extra_shift_amount"),
                                    rs.getObject("account_id", UUID.class),
                                    rs.getObject("earner_user_id", UUID.class),
                                    rs.getString("match_merchant_key"),
                                    rs.getBoolean("active")));

    private static final String SELECT =
            """
            select id, name, type, schedule, planned_amount, range_low, range_high,
                   extra_shift_amount, account_id, earner_user_id, match_merchant_key, active
            from income_sources
            where household_id = :householdId
            """;

    private final JdbcClient jdbcClient;

    public IncomeSourceRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Active ones first, then oldest first. */
    public List<IncomeSource> list(UUID householdId) {
        return jdbcClient
                .sql(SELECT + " order by active desc, created_at, id")
                .param("householdId", householdId)
                .query(SOURCE)
                .list();
    }

    /** The ones the plan counts, oldest first. */
    public List<IncomeSource> active(UUID householdId) {
        return jdbcClient
                .sql(SELECT + " and active order by created_at, id")
                .param("householdId", householdId)
                .query(SOURCE)
                .list();
    }

    public Optional<IncomeSource> find(UUID householdId, UUID id) {
        return jdbcClient
                .sql(SELECT + " and id = :id")
                .param("householdId", householdId)
                .param("id", id)
                .query(SOURCE)
                .optional();
    }

    /** Adds the source and returns its id. */
    public UUID insert(UUID householdId, IncomeSource.Details source) {
        UUID id = UUID.randomUUID();
        withDetails(
                        jdbcClient.sql(
                                """
                                insert into income_sources
                                    (id, household_id, name, type, schedule, planned_amount,
                                     range_low, range_high, extra_shift_amount, account_id,
                                     earner_user_id, match_merchant_key, active)
                                values (:id, :householdId, :name, :type, :schedule, :plannedAmount,
                                        :rangeLow, :rangeHigh, :extraShiftAmount, :accountId,
                                        :earnerUserId, :matchMerchantKey, :active)
                                """),
                        source)
                .param("id", id)
                .param("householdId", householdId)
                .update();
        return id;
    }

    /** Replaces everything a person sets; false when it isn't the household's. */
    public boolean update(UUID householdId, UUID id, IncomeSource.Details source) {
        return withDetails(
                                jdbcClient.sql(
                                        """
                                        update income_sources
                                        set name = :name, type = :type, schedule = :schedule,
                                            planned_amount = :plannedAmount, range_low = :rangeLow,
                                            range_high = :rangeHigh,
                                            extra_shift_amount = :extraShiftAmount,
                                            account_id = :accountId,
                                            earner_user_id = :earnerUserId,
                                            match_merchant_key = :matchMerchantKey,
                                            active = :active
                                        where household_id = :householdId and id = :id
                                        """),
                                source)
                        .param("householdId", householdId)
                        .param("id", id)
                        .update()
                > 0;
    }

    /** False when it isn't the household's. */
    public boolean delete(UUID householdId, UUID id) {
        return jdbcClient
                        .sql(
                                "delete from income_sources"
                                        + " where household_id = :householdId and id = :id")
                        .param("householdId", householdId)
                        .param("id", id)
                        .update()
                > 0;
    }

    /** The {@link IncomeProposal#matchKey}s never to propose again. */
    public Set<String> dismissedMatchKeys(UUID householdId) {
        return new HashSet<>(
                jdbcClient
                        .sql(
                                "select match_key from income_source_dismissals"
                                        + " where household_id = :householdId")
                        .param("householdId", householdId)
                        .query(String.class)
                        .list());
    }

    public void dismiss(UUID householdId, String matchKey) {
        jdbcClient
                .sql(
                        """
                        insert into income_source_dismissals (household_id, match_key)
                        values (:householdId, :matchKey)
                        on conflict (household_id, match_key) do nothing
                        """)
                .param("householdId", householdId)
                .param("matchKey", matchKey)
                .update();
    }

    public void clearDismissal(UUID householdId, String matchKey) {
        jdbcClient
                .sql(
                        "delete from income_source_dismissals"
                                + " where household_id = :householdId and match_key = :matchKey")
                .param("householdId", householdId)
                .param("matchKey", matchKey)
                .update();
    }

    private static JdbcClient.StatementSpec withDetails(
            JdbcClient.StatementSpec sql, IncomeSource.Details source) {
        return sql.param("name", source.name())
                .param("type", source.type().key())
                .param("schedule", source.schedule().key())
                .param("plannedAmount", source.plannedAmount())
                .param("rangeLow", source.rangeLow())
                .param("rangeHigh", source.rangeHigh())
                .param("extraShiftAmount", source.extraShiftAmount())
                .param("accountId", source.accountId())
                .param("earnerUserId", source.earnerUserId())
                .param("matchMerchantKey", source.matchMerchantKey())
                .param("active", source.active());
    }
}
