package com.rankedfinance.plan;

import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The household's plan choices: one plan per household. Every query is scoped to it. */
@Repository
public class PlanRepository {

    private static final RowMapper<PlanGoal> GOAL =
            (rs, rowNum) -> {
                String afterRank = rs.getString("after_rank");
                String eventPreset = rs.getString("event_preset");
                return new PlanGoal(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getBigDecimal("target_amount"),
                        rs.getObject("target_date", LocalDate.class),
                        rs.getObject("account_id", UUID.class),
                        afterRank == null ? null : Rank.of(afterRank),
                        rs.getInt("position"),
                        eventPreset == null ? null : LifeEventPreset.of(eventPreset),
                        rs.getBigDecimal("monthly_cost_change"),
                        rs.getObject("cost_change_retired_on", LocalDate.class));
            };

    // Gaps in ladder order, null (before every rank) first, then by position.
    private static final String SELECT_GOALS =
            """
            select g.id, g.name, g.target_amount, g.target_date, g.account_id, g.after_rank,
                   g.position, g.event_preset, g.monthly_cost_change, g.cost_change_retired_on
            from plan_goals g
            left join rank_definitions r on r.key = g.after_rank
            where g.household_id = :householdId
            """;

    private final JdbcClient jdbcClient;

    public PlanRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public List<PlanGoal> goals(UUID householdId) {
        return jdbcClient
                .sql(SELECT_GOALS + " order by coalesce(r.position, -1), g.position, g.id")
                .param("householdId", householdId)
                .query(GOAL)
                .list();
    }

    public Optional<PlanGoal> goal(UUID householdId, UUID id) {
        return jdbcClient
                .sql(SELECT_GOALS + " and g.id = :id")
                .param("householdId", householdId)
                .param("id", id)
                .query(GOAL)
                .optional();
    }

    /** Adds a goal that changes nothing about monthly spending. */
    public UUID insertGoal(
            UUID householdId,
            String name,
            BigDecimal targetAmount,
            LocalDate targetDate,
            UUID accountId,
            Rank afterRank) {
        return insertGoal(
                householdId,
                new PlanGoal.Details(
                        name, targetAmount, targetDate, accountId, null, BigDecimal.ZERO, null),
                afterRank);
    }

    /** Adds the goal at the end of its gap and returns its id. */
    public UUID insertGoal(UUID householdId, PlanGoal.Details goal, Rank afterRank) {
        UUID id = UUID.randomUUID();
        jdbcClient
                .sql(
                        """
                        insert into plan_goals (id, household_id, name, target_amount, target_date,
                                                account_id, event_preset, monthly_cost_change,
                                                cost_change_retired_on, after_rank, position)
                        values (:id, :householdId, :name, :targetAmount, :targetDate, :accountId,
                                :eventPreset, :monthlyCostChange, :costChangeRetiredOn, :afterRank,
                                (select count(*) from plan_goals
                                 where household_id = :householdId
                                   and after_rank is not distinct from :afterRank))
                        """)
                .param("id", id)
                .param("householdId", householdId)
                .param("name", goal.name())
                .param("targetAmount", goal.targetAmount())
                .param("targetDate", goal.targetDate())
                .param("accountId", goal.accountId())
                .param("eventPreset", key(goal.eventPreset()))
                .param("monthlyCostChange", goal.monthlyCostChange())
                .param("costChangeRetiredOn", goal.costChangeRetiredOn())
                .param("afterRank", key(afterRank))
                .update();
        return id;
    }

    /**
     * Replaces the goal's own fields (not its gap or position); false when it isn't the
     * household's.
     */
    public boolean updateGoal(UUID householdId, UUID id, PlanGoal.Details goal) {
        return jdbcClient
                        .sql(
                                """
                                update plan_goals
                                set name = :name, target_amount = :targetAmount,
                                    target_date = :targetDate, account_id = :accountId,
                                    event_preset = :eventPreset,
                                    monthly_cost_change = :monthlyCostChange,
                                    cost_change_retired_on = :costChangeRetiredOn
                                where household_id = :householdId and id = :id
                                """)
                        .param("householdId", householdId)
                        .param("id", id)
                        .param("name", goal.name())
                        .param("targetAmount", goal.targetAmount())
                        .param("targetDate", goal.targetDate())
                        .param("accountId", goal.accountId())
                        .param("eventPreset", key(goal.eventPreset()))
                        .param("monthlyCostChange", goal.monthlyCostChange())
                        .param("costChangeRetiredOn", goal.costChangeRetiredOn())
                        .update()
                > 0;
    }

    /** Deletes the goal and closes the gap it leaves; false when it isn't the household's. */
    public boolean deleteGoal(UUID householdId, UUID id) {
        Optional<PlanGoal> goal = goal(householdId, id);
        if (goal.isEmpty()) {
            return false;
        }
        jdbcClient
                .sql("delete from plan_goals where household_id = :householdId and id = :id")
                .param("householdId", householdId)
                .param("id", id)
                .update();
        renumber(householdId, idsInGap(householdId, goal.get().afterRank()));
        return true;
    }

    /**
     * Puts the goal in the gap at the index (clamped to the gap's size) and renumbers the gap it
     * left and the gap it joined, so positions stay 0 to n-1. False when it isn't the household's.
     */
    public boolean moveGoal(UUID householdId, UUID id, Rank afterRank, int index) {
        Optional<PlanGoal> goal = goal(householdId, id);
        if (goal.isEmpty()) {
            return false;
        }
        Rank from = goal.get().afterRank();
        List<UUID> target = idsInGap(householdId, afterRank);
        target.remove(id);
        target.add(Math.max(0, Math.min(index, target.size())), id);
        jdbcClient
                .sql(
                        "update plan_goals set after_rank = :afterRank where household_id = :householdId and id = :id")
                .param("afterRank", key(afterRank))
                .param("householdId", householdId)
                .param("id", id)
                .update();
        renumber(householdId, target);
        if (from != afterRank) {
            renumber(householdId, idsInGap(householdId, from));
        }
        return true;
    }

    public PayoffOrder payoffOrder(UUID householdId) {
        return jdbcClient
                .sql("select payoff_order from plan_settings where household_id = :householdId")
                .param("householdId", householdId)
                .query(String.class)
                .optional()
                .map(PayoffOrder::of)
                .orElse(PayoffOrder.HIGHEST_APR);
    }

    public void setPayoffOrder(UUID householdId, PayoffOrder order) {
        jdbcClient
                .sql(
                        """
                        insert into plan_settings (household_id, payoff_order)
                        values (:householdId, :order)
                        on conflict (household_id) do update set payoff_order = excluded.payoff_order
                        """)
                .param("householdId", householdId)
                .param("order", order.key())
                .update();
    }

    public Map<UUID, LoanRoute> routes(UUID householdId) {
        Map<UUID, LoanRoute> routes = new LinkedHashMap<>();
        jdbcClient
                .sql(
                        "select account_id, route from plan_loan_routes where household_id = :householdId"
                                + " order by account_id")
                .param("householdId", householdId)
                .query(
                        (rs, rowNum) ->
                                routes.put(
                                        rs.getObject("account_id", UUID.class),
                                        LoanRoute.of(rs.getString("route"))))
                .list();
        return routes;
    }

    public void setRoute(UUID householdId, UUID accountId, LoanRoute route) {
        jdbcClient
                .sql(
                        """
                        insert into plan_loan_routes (household_id, account_id, route)
                        values (:householdId, :accountId, :route)
                        on conflict (household_id, account_id) do update set route = excluded.route
                        """)
                .param("householdId", householdId)
                .param("accountId", accountId)
                .param("route", route.key())
                .update();
    }

    public void clearRoute(UUID householdId, UUID accountId) {
        jdbcClient
                .sql(
                        "delete from plan_loan_routes where household_id = :householdId"
                                + " and account_id = :accountId")
                .param("householdId", householdId)
                .param("accountId", accountId)
                .update();
    }

    private List<UUID> idsInGap(UUID householdId, Rank afterRank) {
        return new ArrayList<>(
                jdbcClient
                        .sql(
                                """
                                select id from plan_goals
                                where household_id = :householdId and after_rank is not distinct from :afterRank
                                order by position, id
                                """)
                        .param("householdId", householdId)
                        .param("afterRank", key(afterRank))
                        .query(UUID.class)
                        .list());
    }

    private void renumber(UUID householdId, List<UUID> ids) {
        for (int position = 0; position < ids.size(); position++) {
            jdbcClient
                    .sql(
                            "update plan_goals set position = :position"
                                    + " where household_id = :householdId and id = :id")
                    .param("position", position)
                    .param("householdId", householdId)
                    .param("id", ids.get(position))
                    .update();
        }
    }

    private static String key(Rank rank) {
        return rank == null ? null : rank.key();
    }

    private static String key(LifeEventPreset preset) {
        return preset == null ? null : preset.key();
    }
}
