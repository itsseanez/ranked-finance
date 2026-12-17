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

/** The user's own plan choices. Every query is scoped to the user. */
@Repository
public class PlanRepository {

    private static final RowMapper<PlanGoal> GOAL =
            (rs, rowNum) -> {
                String afterRank = rs.getString("after_rank");
                return new PlanGoal(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getBigDecimal("target_amount"),
                        rs.getObject("target_date", LocalDate.class),
                        rs.getObject("account_id", UUID.class),
                        afterRank == null ? null : Rank.of(afterRank),
                        rs.getInt("position"));
            };

    // Gaps in ladder order, null (before every rank) first, then by position.
    private static final String SELECT_GOALS =
            """
            select g.id, g.name, g.target_amount, g.target_date, g.account_id, g.after_rank,
                   g.position
            from plan_goals g
            left join rank_definitions r on r.key = g.after_rank
            where g.user_id = :userId
            """;

    private final JdbcClient jdbcClient;

    public PlanRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public List<PlanGoal> goals(UUID userId) {
        return jdbcClient
                .sql(SELECT_GOALS + " order by coalesce(r.position, -1), g.position, g.id")
                .param("userId", userId)
                .query(GOAL)
                .list();
    }

    public Optional<PlanGoal> goal(UUID userId, UUID id) {
        return jdbcClient
                .sql(SELECT_GOALS + " and g.id = :id")
                .param("userId", userId)
                .param("id", id)
                .query(GOAL)
                .optional();
    }

    /** Adds the goal at the end of its gap and returns its id. */
    public UUID insertGoal(
            UUID userId,
            String name,
            BigDecimal targetAmount,
            LocalDate targetDate,
            UUID accountId,
            Rank afterRank) {
        UUID id = UUID.randomUUID();
        jdbcClient
                .sql(
                        """
                        insert into plan_goals (id, user_id, name, target_amount, target_date,
                                                account_id, after_rank, position)
                        values (:id, :userId, :name, :targetAmount, :targetDate, :accountId,
                                :afterRank,
                                (select count(*) from plan_goals
                                 where user_id = :userId
                                   and after_rank is not distinct from :afterRank))
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("name", name)
                .param("targetAmount", targetAmount)
                .param("targetDate", targetDate)
                .param("accountId", accountId)
                .param("afterRank", key(afterRank))
                .update();
        return id;
    }

    /** Replaces the goal's own fields (not its gap or position); false when it isn't yours. */
    public boolean updateGoal(
            UUID userId,
            UUID id,
            String name,
            BigDecimal targetAmount,
            LocalDate targetDate,
            UUID accountId) {
        return jdbcClient
                        .sql(
                                """
                                update plan_goals
                                set name = :name, target_amount = :targetAmount,
                                    target_date = :targetDate, account_id = :accountId
                                where user_id = :userId and id = :id
                                """)
                        .param("userId", userId)
                        .param("id", id)
                        .param("name", name)
                        .param("targetAmount", targetAmount)
                        .param("targetDate", targetDate)
                        .param("accountId", accountId)
                        .update()
                > 0;
    }

    /** Deletes the goal and closes the gap it leaves; false when it isn't yours. */
    public boolean deleteGoal(UUID userId, UUID id) {
        Optional<PlanGoal> goal = goal(userId, id);
        if (goal.isEmpty()) {
            return false;
        }
        jdbcClient
                .sql("delete from plan_goals where user_id = :userId and id = :id")
                .param("userId", userId)
                .param("id", id)
                .update();
        renumber(userId, idsInGap(userId, goal.get().afterRank()));
        return true;
    }

    /**
     * Puts the goal in the gap at the index (clamped to the gap's size) and renumbers the gap it
     * left and the gap it joined, so positions stay 0 to n-1. False when it isn't yours.
     */
    public boolean moveGoal(UUID userId, UUID id, Rank afterRank, int index) {
        Optional<PlanGoal> goal = goal(userId, id);
        if (goal.isEmpty()) {
            return false;
        }
        Rank from = goal.get().afterRank();
        List<UUID> target = idsInGap(userId, afterRank);
        target.remove(id);
        target.add(Math.max(0, Math.min(index, target.size())), id);
        jdbcClient
                .sql(
                        "update plan_goals set after_rank = :afterRank where user_id = :userId and id = :id")
                .param("afterRank", key(afterRank))
                .param("userId", userId)
                .param("id", id)
                .update();
        renumber(userId, target);
        if (from != afterRank) {
            renumber(userId, idsInGap(userId, from));
        }
        return true;
    }

    public PayoffOrder payoffOrder(UUID userId) {
        return jdbcClient
                .sql("select payoff_order from plan_settings where user_id = :userId")
                .param("userId", userId)
                .query(String.class)
                .optional()
                .map(PayoffOrder::of)
                .orElse(PayoffOrder.HIGHEST_APR);
    }

    public void setPayoffOrder(UUID userId, PayoffOrder order) {
        jdbcClient
                .sql(
                        """
                        insert into plan_settings (user_id, payoff_order)
                        values (:userId, :order)
                        on conflict (user_id) do update set payoff_order = excluded.payoff_order
                        """)
                .param("userId", userId)
                .param("order", order.key())
                .update();
    }

    public Map<UUID, LoanRoute> routes(UUID userId) {
        Map<UUID, LoanRoute> routes = new LinkedHashMap<>();
        jdbcClient
                .sql(
                        "select account_id, route from plan_loan_routes where user_id = :userId"
                                + " order by account_id")
                .param("userId", userId)
                .query(
                        (rs, rowNum) ->
                                routes.put(
                                        rs.getObject("account_id", UUID.class),
                                        LoanRoute.of(rs.getString("route"))))
                .list();
        return routes;
    }

    public void setRoute(UUID userId, UUID accountId, LoanRoute route) {
        jdbcClient
                .sql(
                        """
                        insert into plan_loan_routes (user_id, account_id, route)
                        values (:userId, :accountId, :route)
                        on conflict (user_id, account_id) do update set route = excluded.route
                        """)
                .param("userId", userId)
                .param("accountId", accountId)
                .param("route", route.key())
                .update();
    }

    public void clearRoute(UUID userId, UUID accountId) {
        jdbcClient
                .sql(
                        "delete from plan_loan_routes where user_id = :userId"
                                + " and account_id = :accountId")
                .param("userId", userId)
                .param("accountId", accountId)
                .update();
    }

    private List<UUID> idsInGap(UUID userId, Rank afterRank) {
        return new ArrayList<>(
                jdbcClient
                        .sql(
                                """
                                select id from plan_goals
                                where user_id = :userId and after_rank is not distinct from :afterRank
                                order by position, id
                                """)
                        .param("userId", userId)
                        .param("afterRank", key(afterRank))
                        .query(UUID.class)
                        .list());
    }

    private void renumber(UUID userId, List<UUID> ids) {
        for (int position = 0; position < ids.size(); position++) {
            jdbcClient
                    .sql(
                            "update plan_goals set position = :position"
                                    + " where user_id = :userId and id = :id")
                    .param("position", position)
                    .param("userId", userId)
                    .param("id", ids.get(position))
                    .update();
        }
    }

    private static String key(Rank rank) {
        return rank == null ? null : rank.key();
    }
}
