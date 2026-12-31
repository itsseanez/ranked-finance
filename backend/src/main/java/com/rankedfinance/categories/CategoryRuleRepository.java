package com.rankedfinance.categories;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CategoryRuleRepository {

    private static final String SELECT =
            "select id, household_id, pattern, match, category_id, priority from category_rules";

    private static final RowMapper<CategoryRule> ROW_MAPPER =
            (rs, rowNum) ->
                    new CategoryRule(
                            rs.getObject("id", UUID.class),
                            rs.getObject("household_id", UUID.class),
                            rs.getString("pattern"),
                            CategoryRule.Match.fromDb(rs.getString("match")),
                            rs.getObject("category_id", UUID.class),
                            rs.getInt("priority"));

    private final JdbcClient jdbcClient;

    public CategoryRuleRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Starter rules belong to the install, not a household. */
    public List<CategoryRule> starterRules() {
        return jdbcClient
                .sql(SELECT + " where household_id is null order by priority desc, pattern")
                .query(ROW_MAPPER)
                .list();
    }

    /** The household's own rules ("always for this merchant"), made by any of its people. */
    public List<CategoryRule> householdRules(UUID householdId) {
        return jdbcClient
                .sql(SELECT + " where household_id = :householdId order by pattern")
                .param("householdId", householdId)
                .query(ROW_MAPPER)
                .list();
    }

    /**
     * Saves "this merchant is this category" for the household: an exact rule, replacing any
     * earlier one, whoever made it. Keyed by household and pattern (V36), so one person may keep
     * the same merchant rule in each of their households. The rule keeps its id, so any tags it
     * adds stay.
     */
    public CategoryRule saveUserRule(UUID householdId, String merchantKey, UUID categoryId) {
        return jdbcClient
                .sql(
                        """
                        insert into category_rules
                          (id, household_id, pattern, match, category_id, priority)
                        values (:id, :householdId, :pattern, 'exact', :categoryId, 0)
                        on conflict (household_id, pattern)
                        do update set category_id = excluded.category_id
                        returning id, household_id, pattern, match, category_id, priority
                        """)
                .param("id", UUID.randomUUID())
                .param("householdId", householdId)
                .param("pattern", merchantKey)
                .param("categoryId", categoryId)
                .query(ROW_MAPPER)
                .single();
    }

    /**
     * The household's exact rule for this merchant, made without a category when there is none yet,
     * so tags can hang on it. An existing rule keeps its category.
     */
    public CategoryRule ensureUserRule(UUID householdId, String merchantKey) {
        return jdbcClient
                .sql(
                        """
                        insert into category_rules
                          (id, household_id, pattern, match, category_id, priority)
                        values (:id, :householdId, :pattern, 'exact', null, 0)
                        on conflict (household_id, pattern)
                        -- Changes nothing, but "do nothing" would return no row.
                        do update set pattern = category_rules.pattern
                        returning id, household_id, pattern, match, category_id, priority
                        """)
                .param("id", UUID.randomUUID())
                .param("householdId", householdId)
                .param("pattern", merchantKey)
                .query(ROW_MAPPER)
                .single();
    }
}
