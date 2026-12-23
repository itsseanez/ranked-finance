package com.rankedfinance.categories;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Loads the category list and starter rules from JSON on every startup, so editing the files (not
 * code) changes them. Categories are upserted by key and never deleted, because transactions may
 * point at one; starter rules are replaced as a set. A rule's {@code priority} is optional (default
 * 0); a higher priority wins before a longer pattern does.
 */
@Component
public class StarterData {

    private static final Logger log = LoggerFactory.getLogger(StarterData.class);

    private final JdbcClient jdbcClient;
    // A TransactionTemplate runs a block in one transaction, like wrapping it in BEGIN/COMMIT. It
    // is used instead of @Transactional because the event handler calls load() on the same object,
    // and Spring's annotation only works on calls that go through its proxy.
    private final TransactionTemplate transaction;
    private final JsonMapper json = JsonMapper.builder().build();

    public StarterData(JdbcClient jdbcClient, PlatformTransactionManager transactionManager) {
        this.jdbcClient = jdbcClient;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // Before CategoryBackfill (Order 1), which needs the categories loaded.
    @EventListener(ApplicationReadyEvent.class)
    @Order(0)
    void loadOnStartup() {
        try {
            load();
        } catch (RuntimeException e) {
            // A fixed message: startup continues, and nothing from the failure is echoed.
            log.error("Could not load the starter categories and rules.");
        }
    }

    public void load() {
        JsonNode groups = read("categories/categories.json").get("groups");
        JsonNode rules = read("categories/starter-rules.json");
        transaction.executeWithoutResult(
                status -> {
                    loadCategories(groups);
                    replaceStarterRules(rules);
                });
    }

    private void loadCategories(JsonNode groups) {
        int position = 0;
        for (JsonNode group : groups) {
            String kind = group.get("kind").asString();
            UUID groupId =
                    upsertCategory(
                            group.get("key").asString(),
                            group.get("name").asString(),
                            null,
                            kind,
                            position++);
            for (JsonNode category : group.get("categories")) {
                upsertCategory(
                        category.get("key").asString(),
                        category.get("name").asString(),
                        groupId,
                        kind,
                        position++);
            }
        }
    }

    private UUID upsertCategory(String key, String name, UUID parentId, String kind, int position) {
        return jdbcClient
                .sql(
                        """
                        insert into categories (id, key, name, parent_id, kind, position)
                        values (:id, :key, :name, :parentId, :kind, :position)
                        on conflict (key) do update
                          set name = excluded.name, parent_id = excluded.parent_id,
                              kind = excluded.kind, position = excluded.position
                        returning id
                        """)
                .param("id", UUID.randomUUID())
                .param("key", key)
                .param("name", name)
                .param("parentId", parentId)
                .param("kind", kind)
                .param("position", position)
                .query(UUID.class)
                .single();
    }

    private void replaceStarterRules(JsonNode rules) {
        jdbcClient.sql("delete from category_rules where household_id is null").update();
        for (JsonNode rule : rules) {
            jdbcClient
                    .sql(
                            """
                            insert into category_rules (id, household_id, pattern, match, category_id, priority)
                            select :id, null, :pattern, 'contains', id, :priority
                            from categories where key = :category
                            """)
                    .param("id", UUID.randomUUID())
                    .param("pattern", rule.get("pattern").asString())
                    .param("category", rule.get("category").asString())
                    // Optional; a generic pattern (AUTOPAY) gets a negative one so any specific
                    // merchant in the same description wins.
                    .param("priority", rule.has("priority") ? rule.get("priority").asInt() : 0)
                    .update();
        }
    }

    private JsonNode read(String resource) {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("missing resource " + resource);
            }
            return json.readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + resource, e);
        }
    }
}
