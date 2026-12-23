package com.rankedfinance.user;

import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class UserRepository {

    /**
     * The Postgres advisory lock that makes two first-run setups take turns. Any number works as
     * long as nothing else uses it.
     */
    private static final long FIRST_RUN_SETUP_LOCK = 34001;

    private final JdbcClient jdbcClient;

    public UserRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Creates the install's single owner. v1 allows exactly one user, so a second call fails. */
    @Transactional
    public User createOwner(String email, String displayName) {
        if (count() > 0) {
            throw new IllegalStateException("owner already exists");
        }
        return jdbcClient
                .sql(
                        """
                        insert into users (id, email, display_name)
                        values (:id, :email, :displayName)
                        returning id, email, display_name, birth_year, sex, marital_status,
                                  living_situation, country, time_zone, home_currency
                        """)
                .param("id", UUID.randomUUID())
                .param("email", email)
                .param("displayName", displayName)
                .query(User.class)
                .single();
    }

    /**
     * Creates the owner unless one already exists, then returns the owner with this email. The
     * insert is one statement, so two setups at once can't race. Empty when the install's owner has
     * a different email (OWNER_EMAIL changed after setup started).
     */
    @Transactional
    public Optional<User> findOrCreateOwner(String email, String displayName) {
        // The database no longer allows only one user (households can have several), so this
        // method keeps the rule: setup creates a user only on an empty install. The advisory lock
        // (a named lock Postgres releases at commit) makes two setups at once take turns.
        lockFirstRunSetup();
        if (count() > 0) {
            return findByEmail(email);
        }
        jdbcClient
                .sql(
                        """
                        insert into users (id, email, display_name)
                        values (:id, :email, :displayName)
                        on conflict do nothing
                        """)
                .param("id", UUID.randomUUID())
                .param("email", email)
                .param("displayName", displayName)
                .update();
        return findByEmail(email);
    }

    /**
     * Makes concurrent first-run setups take turns until the caller's transaction ends. Call it
     * inside a transaction, first.
     */
    public void lockFirstRunSetup() {
        jdbcClient
                .sql("select pg_advisory_xact_lock(:key)")
                .param("key", FIRST_RUN_SETUP_LOCK)
                .query()
                .singleValue();
    }

    /**
     * Sets the household's time zone from an admin's browser only while it has none yet (the spec's
     * "set from the first admin's browser at first sign-in"), and the user's own column with it
     * until Task 16 drops that column. Afterwards admins change it in household settings.
     */
    @Transactional
    public void setTimeZoneIfUnset(UUID userId, UUID householdId, String timeZone) {
        int set =
                jdbcClient
                        .sql(
                                """
                                update households set time_zone = :timeZone
                                where id = :household and time_zone is null
                                """)
                        .param("timeZone", timeZone)
                        .param("household", householdId)
                        .update();
        if (set > 0) {
            jdbcClient
                    .sql("update users set time_zone = :timeZone where id = :id")
                    .param("timeZone", timeZone)
                    .param("id", userId)
                    .update();
        }
    }

    /** Finds a user by sign-in email. Passkey login uses it to load the signed-in user. */
    public Optional<User> findByEmail(String email) {
        return jdbcClient
                .sql(
                        """
                        select id, email, display_name, birth_year, sex, marital_status,
                               living_situation, country, time_zone, home_currency
                        from users
                        where email = :email
                        """)
                .param("email", email)
                .query(User.class)
                .optional();
    }

    /**
     * Finds a user whose email matches ignoring case, so "Pat@example.com" can't become a second
     * person beside "pat@example.com" (invites ask for an email). Sign-in itself still matches the
     * stored email exactly, since it is the passkey's user name.
     */
    public Optional<User> findByEmailIgnoringCase(String email) {
        return jdbcClient
                .sql(
                        """
                        select id, email, display_name, birth_year, sex, marital_status,
                               living_situation, country, time_zone, home_currency
                        from users
                        where lower(email) = lower(:email)
                        order by created_at
                        limit 1
                        """)
                .param("email", email)
                .query(User.class)
                .optional();
    }

    /**
     * Creates a person who joined through an invite, with no household yet (the caller adds the
     * membership in the same transaction), and returns their id. A taken email fails on the unique
     * key.
     */
    public UUID createPerson(String email, String displayName) {
        UUID id = UUID.randomUUID();
        jdbcClient
                .sql(
                        """
                        insert into users (id, email, display_name)
                        values (:id, :email, :displayName)
                        """)
                .param("id", id)
                .param("email", email)
                .param("displayName", displayName)
                .update();
        return id;
    }

    /** Finds a user by id: the signed-in user's id from {@link CurrentUser}. */
    public Optional<User> findById(UUID id) {
        return jdbcClient
                .sql(
                        """
                        select id, email, display_name, birth_year, sex, marital_status,
                               living_situation, country, time_zone, home_currency
                        from users
                        where id = :id
                        """)
                .param("id", id)
                .query(User.class)
                .optional();
    }

    /**
     * Used for "today" only until the browser sends the user's zone after first sign-in (null means
     * not set yet). It's the zone the column used to default to.
     */
    public static final ZoneId UNSET_TIME_ZONE = ZoneId.of("America/New_York");

    /**
     * The time zone of the user's current household, which decides what "today" is for them. Until
     * Task 16 drops the old column, a user with no household yet falls back to their own zone.
     */
    public ZoneId timeZone(UUID userId) {
        return jdbcClient
                .sql(
                        """
                        select coalesce(h.time_zone, u.time_zone)
                        from users u
                        left join households h on h.id = u.current_household_id
                        where u.id = :id
                        """)
                .param("id", userId)
                .query(String.class)
                .optional()
                .map(ZoneId::of)
                .orElse(UNSET_TIME_ZONE);
    }

    /**
     * Sets the time zone of the user's current household (and, until Task 16, their own column, so
     * code that still reads it agrees). The caller has already checked it's a valid zone id.
     */
    @Transactional
    public void updateTimeZone(UUID userId, String timeZone) {
        jdbcClient
                .sql(
                        """
                        update households set time_zone = :timeZone
                        where id = (select current_household_id from users where id = :id)
                        """)
                .param("timeZone", timeZone)
                .param("id", userId)
                .update();
        jdbcClient
                .sql("update users set time_zone = :timeZone where id = :id")
                .param("timeZone", timeZone)
                .param("id", userId)
                .update();
    }

    /** The household the user is currently working in; empty before setup creates one. */
    public Optional<UUID> currentHouseholdId(UUID userId) {
        return jdbcClient
                .sql("select current_household_id from users where id = :id")
                .param("id", userId)
                .query(UUID.class)
                .optional();
    }

    /** Remembers the household the user last worked in; null when they have none left. */
    public void setCurrentHousehold(UUID userId, UUID householdId) {
        jdbcClient
                .sql("update users set current_household_id = :household where id = :id")
                .param("household", householdId)
                .param("id", userId)
                .update();
    }

    /** True when the owner said they don't own the home they live in. */
    public boolean ownsNoHome(UUID userId) {
        return jdbcClient
                .sql("select owns_no_home from users where id = :id")
                .param("id", userId)
                .query(Boolean.class)
                .single();
    }

    /**
     * The household's answer to "do you own your home?": true when any of its current members said
     * they don't. The rank reads this, since the household has one rank and the answer is stored
     * per person.
     */
    public boolean householdOwnsNoHome(UUID householdId) {
        return jdbcClient
                .sql(
                        """
                        select exists (
                            select 1 from household_members m
                            join users u on u.id = m.user_id
                            where m.household_id = :householdId and u.owns_no_home)
                        """)
                .param("householdId", householdId)
                .query(Boolean.class)
                .single();
    }

    public void setOwnsNoHome(UUID userId, boolean value) {
        jdbcClient
                .sql("update users set owns_no_home = :value where id = :id")
                .param("value", value)
                .param("id", userId)
                .update();
    }

    /** The home currency of the user's current household (their own column until Task 16). */
    public String homeCurrency(UUID userId) {
        return jdbcClient
                .sql(
                        """
                        select coalesce(h.home_currency, u.home_currency)
                        from users u
                        left join households h on h.id = u.current_household_id
                        where u.id = :id
                        """)
                .param("id", userId)
                .query(String.class)
                .single();
    }

    /**
     * Counts every user on the install. Deliberately not scoped to one user: it guards the
     * single-owner rule.
     */
    public long count() {
        return jdbcClient.sql("select count(*) from users").query(Long.class).single();
    }

    /**
     * Every user's id, for background jobs that run once per user. Deliberately not scoped to one
     * user.
     */
    public List<UUID> allIds() {
        return jdbcClient.sql("select id from users").query(UUID.class).list();
    }
}
