package com.rankedfinance.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestcontainersConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

// v1 has exactly one user per install: the owner. A second owner would let a stranger in.
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, UserRepository.class})
class UserRepositoryTest {

    @Autowired UserRepository users;
    @Autowired JdbcClient jdbcClient;

    @Test
    void secondOwnerIsRejected() {
        users.createOwner("owner@example.com", "Owner");

        assertThatThrownBy(() -> users.createOwner("second@example.com", "Second"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("owner already exists");
        assertThat(users.count()).isEqualTo(1);
    }

    // One SQL statement, so two setups at once can't both create an owner or fail with a 500.
    @Test
    void findOrCreateOwnerCreatesTheOwnerOnce() {
        User first = users.findOrCreateOwner("owner@example.com", "Owner").orElseThrow();
        User second = users.findOrCreateOwner("owner@example.com", "Owner").orElseThrow();

        assertThat(second).isEqualTo(first);
        assertThat(users.count()).isEqualTo(1);
    }

    @Test
    void findOrCreateOwnerFindsNoOneForAnotherEmail() {
        users.createOwner("owner@example.com", "Owner");

        assertThat(users.findOrCreateOwner("other@example.com", "Other")).isEmpty();
        assertThat(users.count()).isEqualTo(1);
    }

    @Test
    void findsTheOwnerByEmail() {
        User owner = users.createOwner("owner@example.com", "Owner");

        assertThat(users.findByEmail("owner@example.com")).contains(owner);
        assertThat(users.findByEmail("nobody@example.com")).isEmpty();
    }

    // design.md: the time zone is set from the browser at first sign-in. Null means "not set yet",
    // so the frontend can tell it apart from a zone the user chose and never overwrite that.
    @Test
    void newOwnerHasNoTimeZoneUntilOneIsSet() {
        User owner = users.createOwner("owner@example.com", "Owner");

        assertThat(users.findById(owner.id()).orElseThrow().timeZone()).isNull();
        // Until then, "today" uses the zone the column used to default to.
        assertThat(users.timeZone(owner.id())).isEqualTo(java.time.ZoneId.of("America/New_York"));
    }

    @Test
    void updatesTheTimeZone() {
        User owner = users.createOwner("owner@example.com", "Owner");

        users.updateTimeZone(owner.id(), "America/Vancouver");

        assertThat(users.timeZone(owner.id())).isEqualTo(java.time.ZoneId.of("America/Vancouver"));
    }

    // The Java check above can lose a race (two registrations at once both see zero users),
    // so the database itself must refuse a second row, even when the check is bypassed.
    @Test
    void databaseRejectsASecondUserRow() {
        insertUserRow("owner@example.com");

        assertThatThrownBy(() -> insertUserRow("second@example.com"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void insertUserRow(String email) {
        jdbcClient
                .sql("insert into users (id, email, display_name) values (:id, :email, :name)")
                .param("id", UUID.randomUUID())
                .param("email", email)
                .param("name", "Owner")
                .update();
    }

    @Test
    void ownsNoHomeDefaultsToFalseAndCanBeSet() {
        UUID owner = users.createOwner("owner@example.com", "Owner").id();
        assertThat(users.ownsNoHome(owner)).isFalse();

        users.setOwnsNoHome(owner, true);
        assertThat(users.ownsNoHome(owner)).isTrue();

        users.setOwnsNoHome(owner, false);
        assertThat(users.ownsNoHome(owner)).isFalse();
    }

    // design.md: one 7% estimate replaced the three views (Dec 22, 2026), so nothing is stored.
    @Test
    void usersNoLongerStoreAnEstimateView() {
        Integer columns =
                jdbcClient
                        .sql(
                                """
                                select count(*) from information_schema.columns
                                 where table_name = 'users' and column_name = 'estimate_view'
                                """)
                        .query(Integer.class)
                        .single();
        assertThat(columns).isZero();
    }
}
