package com.rankedfinance.categories;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The category list is shared by every user, so these queries have no user id. */
@Repository
public class CategoryRepository {

    private static final String SELECT =
            "select id, key, name, parent_id, kind, position from categories";

    private static final RowMapper<Category> ROW_MAPPER =
            (rs, rowNum) ->
                    new Category(
                            rs.getObject("id", UUID.class),
                            rs.getString("key"),
                            rs.getString("name"),
                            rs.getObject("parent_id", UUID.class),
                            CategoryKind.fromDb(rs.getString("kind")),
                            rs.getInt("position"));

    private final JdbcClient jdbcClient;

    public CategoryRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public List<Category> findAll() {
        return jdbcClient.sql(SELECT + " order by position, key").query(ROW_MAPPER).list();
    }

    public Optional<Category> findByKey(String key) {
        return jdbcClient
                .sql(SELECT + " where key = :key")
                .param("key", key)
                .query(ROW_MAPPER)
                .optional();
    }

    /** The category for transactions nothing matched. Starter data always loads it. */
    public Category uncategorized() {
        return findByKey("uncategorized")
                .orElseThrow(() -> new IllegalStateException("starter categories are not loaded"));
    }
}
