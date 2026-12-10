package com.rankedfinance.ranks;

import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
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
 * Loads {@code ranks/ranks.json} into {@code rank_definitions} on every startup, so editing the
 * file (not code) changes the rules. Rows are upserted by key and never deleted, because stored
 * rank days point at them.
 */
@Component
public class RankDefinitions {

    private static final Logger log = LoggerFactory.getLogger(RankDefinitions.class);

    private final JdbcClient jdbcClient;
    // A TransactionTemplate runs a block in one transaction, like wrapping it in BEGIN/COMMIT.
    private final TransactionTemplate transaction;
    private final JsonMapper json = JsonMapper.builder().build();

    public RankDefinitions(JdbcClient jdbcClient, PlatformTransactionManager transactionManager) {
        this.jdbcClient = jdbcClient;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(0)
    void loadOnStartup() {
        try {
            load();
            // Build the rules once now, so a bad file or table stops startup instead of failing
            // on the first request. A wrong rank rule must never be served.
            rules();
        } catch (RuntimeException e) {
            // A fixed message and no cause: nothing from the data is echoed.
            log.error("Could not load the rank definitions.");
            throw new IllegalStateException("The rank definitions are incomplete.");
        }
    }

    public void load() {
        JsonNode ranks = read("ranks/ranks.json");
        transaction.executeWithoutResult(
                status -> {
                    int position = 0;
                    for (JsonNode rank : ranks) {
                        upsert(rank, position++);
                    }
                });
    }

    /** The current rules, read from the table on each call so a changed row takes effect. */
    public RankRules rules() {
        Map<Rank, RankRules.Definition> rows = new EnumMap<>(Rank.class);
        jdbcClient
                .sql(
                        "select key, name, earn_days, drop_days, grace_days, measure, window_days,"
                                + " params::text as params"
                                + " from rank_definitions")
                .query(
                        (rs, rowNum) -> {
                            Rank rank = Rank.of(rs.getString("key"));
                            rows.put(
                                    rank,
                                    new RankRules.Definition(
                                            rs.getString("name"),
                                            rs.getInt("earn_days"),
                                            rs.getInt("drop_days"),
                                            rs.getInt("grace_days"),
                                            Measure.of(rs.getString("measure")),
                                            // getObject keeps a null window null; getInt gives 0.
                                            rs.getObject("window_days", Integer.class),
                                            params(rs.getString("params"))));
                            return rank;
                        })
                .list();
        return new RankRules(rows);
    }

    private Map<String, String> params(String text) {
        Map<String, String> params = new LinkedHashMap<>();
        json.readTree(text).forEachEntry((key, value) -> params.put(key, value.asString()));
        return params;
    }

    private void upsert(JsonNode rank, int position) {
        jdbcClient
                .sql(
                        """
                        insert into rank_definitions (key, position, name, earn_days, drop_days,
                                                  grace_days, measure, window_days, params)
                        values (:key, :position, :name, :earnDays, :dropDays,
                                :graceDays, :measure, :windowDays, cast(:params as jsonb))
                        on conflict (key) do update
                          set position = excluded.position, name = excluded.name,
                              earn_days = excluded.earn_days, drop_days = excluded.drop_days,
                              grace_days = excluded.grace_days, measure = excluded.measure,
                              window_days = excluded.window_days,
                              params = excluded.params
                        """)
                .param("key", rank.get("key").asString())
                .param("position", position)
                .param("name", rank.get("name").asString())
                .param("earnDays", rank.get("earnDays").asInt())
                .param("dropDays", rank.get("dropDays").asInt())
                .param("graceDays", rank.get("graceDays").asInt())
                .param("measure", rank.get("measure").asString())
                .param("windowDays", rank.has("windowDays") ? rank.get("windowDays").asInt() : null)
                .param("params", rank.get("params").toString())
                .update();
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
