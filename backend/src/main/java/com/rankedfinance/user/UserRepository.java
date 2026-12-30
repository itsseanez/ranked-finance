package com.rankedfinance.user;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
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
                        returning id, email, display_name, birth_year, sex, living_situation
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
     * "set from the first admin's browser at first sign-in"). Afterwards admins change it in
     * household settings.
     */
    public void setTimeZoneIfUnset(UUID householdId, String timeZone) {
        jdbcClient
                .sql(
                        """
                        update households set time_zone = :timeZone
                        where id = :household and time_zone is null
                        """)
                .param("timeZone", timeZone)
                .param("household", householdId)
                .update();
    }

    /** Finds a user by sign-in email. Passkey login uses it to load the signed-in user. */
    public Optional<User> findByEmail(String email) {
        return jdbcClient
                .sql(
                        """
                        select id, email, display_name, birth_year, sex, living_situation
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
                        select id, email, display_name, birth_year, sex, living_situation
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
                        select id, email, display_name, birth_year, sex, living_situation
                        from users
                        where id = :id
                        """)
                .param("id", id)
                .query(User.class)
                .optional();
    }

    /** The person's About you; empty when there's no such person. */
    public Optional<AboutYou> aboutYou(UUID id) {
        return jdbcClient
                .sql(
                        """
                        select birth_year, sex, living_situation, gross_income_yearly
                        from users
                        where id = :id
                        """)
                .param("id", id)
                .query(AboutYou.class)
                .optional();
    }

    /**
     * Several people's About you in one query, by person; a person who isn't there is missing from
     * the map. The caller decides who may see whose (people in the same household).
     */
    public Map<UUID, AboutYou> aboutYouFor(List<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return jdbcClient
                .sql(
                        """
                        select id, birth_year, sex, living_situation, gross_income_yearly
                        from users
                        where id = any(:ids)
                        """)
                .param("ids", new SqlArrayValue("uuid", ids.toArray()))
                .query(
                        (rs, row) ->
                                Map.entry(
                                        rs.getObject("id", UUID.class),
                                        new AboutYou(
                                                rs.getObject("birth_year", Integer.class),
                                                rs.getString("sex"),
                                                rs.getString("living_situation"),
                                                rs.getBigDecimal("gross_income_yearly"))))
                .list()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** Replaces the person's About you; the caller has validated it. */
    public void setAboutYou(UUID id, AboutYou about) {
        jdbcClient
                .sql(
                        """
                        update users
                        set birth_year = :birthYear, sex = :sex, living_situation = :living,
                            gross_income_yearly = :income
                        where id = :id
                        """)
                .param("birthYear", about.birthYear())
                .param("sex", about.sex())
                .param("living", about.livingSituation())
                .param("income", about.grossIncomeYearly())
                .param("id", id)
                .update();
    }

    /** Changes a person's display name, the name others in their households see. */
    public void setDisplayName(UUID id, String displayName) {
        jdbcClient
                .sql("update users set display_name = :displayName where id = :id")
                .param("displayName", displayName)
                .param("id", id)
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

    /**
     * Counts every user on the install. Deliberately not scoped to one user: it guards the
     * single-owner rule.
     */
    public long count() {
        return jdbcClient.sql("select count(*) from users").query(Long.class).single();
    }
}
