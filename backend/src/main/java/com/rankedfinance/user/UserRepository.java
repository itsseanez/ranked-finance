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
    static final ZoneId UNSET_TIME_ZONE = ZoneId.of("America/New_York");

    /** The user's time zone, which decides what "today" is for them. */
    public ZoneId timeZone(UUID userId) {
        return jdbcClient
                .sql("select time_zone from users where id = :id")
                .param("id", userId)
                .query(String.class)
                .optional()
                .map(ZoneId::of)
                .orElse(UNSET_TIME_ZONE);
    }

    /** Sets the user's time zone. The caller has already checked it's a valid zone id. */
    public void updateTimeZone(UUID userId, String timeZone) {
        jdbcClient
                .sql("update users set time_zone = :timeZone where id = :id")
                .param("timeZone", timeZone)
                .param("id", userId)
                .update();
    }

    /** Which growth rate the user's projected dates assume; standard until they choose. */
    public EstimateView estimateView(UUID userId) {
        return jdbcClient
                .sql("select estimate_view from users where id = :id")
                .param("id", userId)
                .query(String.class)
                .optional()
                .flatMap(EstimateView::of)
                .orElse(EstimateView.STANDARD);
    }

    public void updateEstimateView(UUID userId, EstimateView view) {
        jdbcClient
                .sql("update users set estimate_view = :view where id = :id")
                .param("view", view.key())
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

    public void setOwnsNoHome(UUID userId, boolean value) {
        jdbcClient
                .sql("update users set owns_no_home = :value where id = :id")
                .param("value", value)
                .param("id", userId)
                .update();
    }

    public String homeCurrency(UUID userId) {
        return jdbcClient
                .sql("select home_currency from users where id = :id")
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
