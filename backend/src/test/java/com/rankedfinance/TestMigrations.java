package com.rankedfinance;

import java.util.Map;
import org.flywaydb.core.Flyway;

/** Migrates a scratch database, for tests that check a migration against older data. */
public final class TestMigrations {

    private TestMigrations() {}

    /**
     * Runs the migrations as the schema owner, up to {@code target} (a version such as "40"), or
     * all of them when it is null.
     *
     * <p>Flyway applies repeatable migrations after the versioned ones even with a target, and
     * {@code R__peer_benchmarks.sql} fills tables that only V44 creates. So a run with a target
     * gives repeatables a prefix no file has, which leaves them out; a later run without a target
     * applies them as usual.
     */
    public static void migrate(String url, String target) {
        var config =
                Flyway.configure()
                        .dataSource(url, "rankedfinance", "rankedfinance")
                        .placeholders(Map.of("app_role", "rankedfinance_app"));
        if (target != null) {
            config.target(target).repeatableSqlMigrationPrefix("NO_REPEATABLES_BEFORE_TARGET");
        }
        config.load().migrate();
    }
}
