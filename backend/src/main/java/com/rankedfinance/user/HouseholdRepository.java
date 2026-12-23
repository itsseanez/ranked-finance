package com.rankedfinance.user;

import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes {@code households}. A {@code @Repository} is a Spring-managed class for database
 * access, like a module that owns its queries and is created once and injected where needed.
 */
@Repository
public class HouseholdRepository {

    /**
     * Used for "today" only until the first admin's browser sends its zone after first sign-in
     * (null means not set yet). It's the zone the users column used to default to.
     */
    public static final ZoneId UNSET_TIME_ZONE = ZoneId.of("America/New_York");

    private final JdbcClient jdbcClient;

    public HouseholdRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Creates a household with no time zone yet and returns its id. */
    public UUID create(String name, String homeCurrency) {
        UUID id = UUID.randomUUID();
        jdbcClient
                .sql("insert into households (id, name, home_currency) values (:id, :name, :cur)")
                .param("id", id)
                .param("name", name)
                .param("cur", homeCurrency)
                .update();
        return id;
    }

    public Optional<Household> find(UUID id) {
        return jdbcClient
                .sql("select id, name, time_zone, home_currency from households where id = :id")
                .param("id", id)
                .query(
                        (rs, rowNum) -> {
                            String zone = rs.getString("time_zone");
                            return new Household(
                                    rs.getObject("id", UUID.class),
                                    rs.getString("name"),
                                    zone == null ? null : ZoneId.of(zone),
                                    rs.getString("home_currency"));
                        })
                .optional();
    }

    /**
     * The household's time zone, which decides what "today" is for everyone in it; {@link
     * #UNSET_TIME_ZONE} until the first admin's browser sends one.
     */
    public ZoneId timeZone(UUID id) {
        return jdbcClient
                .sql("select time_zone from households where id = :id and time_zone is not null")
                .param("id", id)
                .query(String.class)
                .optional()
                .map(ZoneId::of)
                .orElse(UNSET_TIME_ZONE);
    }

    /** The household's home currency, the one its totals add up in. */
    public String homeCurrency(UUID id) {
        return jdbcClient
                .sql("select home_currency from households where id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    /**
     * The household's answer to "do you own your home?": true when someone said they don't. The
     * rank reads it, since the household has one rank.
     */
    public boolean ownsNoHome(UUID id) {
        return jdbcClient
                .sql("select owns_no_home from households where id = :id")
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    public void setOwnsNoHome(UUID id, boolean value) {
        jdbcClient
                .sql("update households set owns_no_home = :value where id = :id")
                .param("value", value)
                .param("id", id)
                .update();
    }

    /** Every household's id, for background jobs that run once per household. */
    public List<UUID> allIds() {
        return jdbcClient.sql("select id from households").query(UUID.class).list();
    }

    public void rename(UUID id, String name) {
        jdbcClient
                .sql("update households set name = :name where id = :id")
                .param("name", name)
                .param("id", id)
                .update();
    }

    /** The caller has already checked it's a valid zone id. */
    public void setTimeZone(UUID id, String zone) {
        jdbcClient
                .sql("update households set time_zone = :zone where id = :id")
                .param("zone", zone)
                .param("id", id)
                .update();
    }
}
