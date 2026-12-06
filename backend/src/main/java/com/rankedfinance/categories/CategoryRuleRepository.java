package com.rankedfinance.categories;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CategoryRuleRepository {

    private static final String SELECT =
            "select id, user_id, pattern, match, category_id, priority from category_rules";

    private static final RowMapper<CategoryRule> ROW_MAPPER =
            (rs, rowNum) ->
                    new CategoryRule(
                            rs.getObject("id", UUID.class),
                            rs.getObject("user_id", UUID.class),
                            rs.getString("pattern"),
                            CategoryRule.Match.fromDb(rs.getString("match")),
                            rs.getObject("category_id", UUID.class),
                            rs.getInt("priority"));

    private final JdbcClient jdbcClient;

    public CategoryRuleRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Starter rules belong to no user. */
    public List<CategoryRule> starterRules() {
        return jdbcClient
                .sql(SELECT + " where user_id is null order by priority desc, pattern")
                .query(ROW_MAPPER)
                .list();
    }

    public List<CategoryRule> userRules(UUID userId) {
        return jdbcClient
                .sql(SELECT + " where user_id = :userId order by pattern")
                .param("userId", userId)
                .query(ROW_MAPPER)
                .list();
    }

    /** Saves "this merchant is this category": an exact rule, replacing any earlier one. */
    public CategoryRule saveUserRule(UUID userId, String merchantKey, UUID categoryId) {
        return jdbcClient
                .sql(
                        """
                        insert into category_rules (id, user_id, pattern, match, category_id, priority)
                        values (:id, :userId, :pattern, 'exact', :categoryId, 0)
                        on conflict (user_id, pattern)
                        do update set category_id = excluded.category_id
                        returning id, user_id, pattern, match, category_id, priority
                        """)
                .param("id", UUID.randomUUID())
                .param("userId", userId)
                .param("pattern", merchantKey)
                .param("categoryId", categoryId)
                .query(ROW_MAPPER)
                .single();
    }
}
