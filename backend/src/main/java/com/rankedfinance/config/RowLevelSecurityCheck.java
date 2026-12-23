package com.rankedfinance.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Checks at startup that row-level security applies to the role the app connects as (ADR 0015, ADR
 * 0030). Postgres skips every policy for a superuser, a role with BYPASSRLS, and the tables' owner
 * (or a member of it), so with DB_USER set to the migration user each household would see the
 * others' rows and nothing would say so. This says so, as a WARN with no names or ids. It doesn't
 * stop the app: the queries still filter by household themselves, and refusing to start would
 * strand an install whose operator can't change roles right away.
 *
 * <p>{@code @EventListener(ApplicationReadyEvent.class)} runs the method once the app has started,
 * like a callback on the server's "listening" event.
 */
@Component
class RowLevelSecurityCheck {

    private static final Logger log = LoggerFactory.getLogger(RowLevelSecurityCheck.class);

    private final JdbcClient jdbcClient;

    RowLevelSecurityCheck(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Whether the policies apply to the connected role; {@code accounts} stands for every table.
     */
    boolean enforced() {
        boolean bypasses =
                jdbcClient
                        .sql(
                                """
                                select r.rolsuper or r.rolbypassrls or exists (
                                    select 1 from pg_class c
                                    join pg_namespace n on n.oid = c.relnamespace
                                    where n.nspname = 'public' and c.relname = 'accounts'
                                      and pg_has_role(current_user, c.relowner, 'USAGE'))
                                from pg_roles r
                                where r.rolname = current_user
                                """)
                        .query(Boolean.class)
                        .single();
        return !bypasses;
    }

    @EventListener(ApplicationReadyEvent.class)
    void warnIfNotEnforced() {
        if (!enforced()) {
            log.warn(
                    "Household isolation is not enforced: the database role the app connects as"
                            + " skips row-level security (it owns the tables, is a superuser, or"
                            + " has BYPASSRLS). Set DB_USER to the app role, not the migration"
                            + " user (ADR 0015).");
        }
    }
}
