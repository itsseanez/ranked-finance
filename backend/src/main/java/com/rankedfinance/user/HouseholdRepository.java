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

    /**
     * Creates a household with no time zone yet and returns its id. Its country follows the home
     * currency (CAD: Canada, else the U.S.), as V45 set it for existing households; an admin can
     * change it.
     */
    public UUID create(String name, String homeCurrency) {
        UUID id = UUID.randomUUID();
        jdbcClient
                .sql(
                        """
                        insert into households (id, name, home_currency, country)
                        values (:id, :name, :cur, :country)
                        """)
                .param("id", id)
                .param("name", name)
                .param("cur", homeCurrency)
                .param("country", "CAD".equals(homeCurrency) ? "CA" : "US")
                .update();
        return id;
    }

    public Optional<Household> find(UUID id) {
        return jdbcClient
                .sql(
                        """
                        select id, name, time_zone, home_currency, country, reference_user_id
                        from households where id = :id
                        """)
                .param("id", id)
                .query(
                        (rs, rowNum) -> {
                            String zone = rs.getString("time_zone");
                            return new Household(
                                    rs.getObject("id", UUID.class),
                                    rs.getString("name"),
                                    zone == null ? null : ZoneId.of(zone),
                                    rs.getString("home_currency"),
                                    rs.getString("country"),
                                    rs.getObject("reference_user_id", UUID.class));
                        })
                .optional();
    }

    /**
     * The person whose About you decides the household's comparison group: the stored reference
     * person while they are still an admin or member, else the admin who joined first (ties by
     * person id, as {@link MembershipRepository#members} orders them). Empty only for a household
     * that doesn't exist or has no admin.
     */
    public Optional<UUID> effectiveReferenceUserId(UUID id) {
        return jdbcClient
                .sql(
                        """
                        select coalesce(
                                 (select m.user_id from household_members m
                                  where m.household_id = h.id
                                    and m.user_id = h.reference_user_id
                                    and m.role in ('admin', 'member')),
                                 (select m.user_id from household_members m
                                  where m.household_id = h.id and m.role = 'admin'
                                  order by m.joined_at, m.user_id
                                  limit 1)) as reference_user_id
                        from households h
                        where h.id = :id
                        """)
                .param("id", id)
                .query((rs, rowNum) -> Optional.ofNullable(rs.getObject(1, UUID.class)))
                .optional()
                .flatMap(found -> found);
    }

    /** The caller has checked the person is an admin or member of the household. */
    public void setReferenceUser(UUID id, UUID userId) {
        jdbcClient
                .sql("update households set reference_user_id = :user where id = :id")
                .param("user", userId)
                .param("id", id)
                .update();
    }

    /**
     * Clears the reference person when it is {@code userId} (they left, were removed, or became a
     * guest), so the household falls back to its longest-standing admin.
     */
    public void clearReferenceUser(UUID id, UUID userId) {
        jdbcClient
                .sql(
                        """
                        update households set reference_user_id = null
                        where id = :id and reference_user_id = :user
                        """)
                .param("id", id)
                .param("user", userId)
                .update();
    }

    /** {@code US} or {@code CA}; the caller has checked it. */
    public void setCountry(UUID id, String country) {
        jdbcClient
                .sql("update households set country = :country where id = :id")
                .param("country", country)
                .param("id", id)
                .update();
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
