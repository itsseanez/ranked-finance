package com.rankedfinance.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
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

    // The database no longer allows only one user (households can have several), so the
    // owner-only rule lives in the repository.
    @Test
    void findOrCreateOwnerNeverAddsASecondUserEvenWithTheIndexGone() {
        users.findOrCreateOwner("owner@example.com", "Owner");

        assertThat(users.findOrCreateOwner("second@example.com", "Second")).isEmpty();
        assertThat(users.count()).isEqualTo(1);
    }

    // The time zone and home currency live on the household the user is currently in.
    @Test
    void timeZoneIsReadAndWrittenOnTheCurrentHousehold() {
        UUID owner = users.createOwner("owner@example.com", "Owner").id();
        UUID household = new HouseholdRepository(jdbcClient).create("H", "CAD");
        users.setCurrentHousehold(owner, household);

        users.updateTimeZone(owner, "America/Vancouver");

        assertThat(users.timeZone(owner)).isEqualTo(java.time.ZoneId.of("America/Vancouver"));
        assertThat(users.homeCurrency(owner)).isEqualTo("CAD");
        assertThat(users.currentHouseholdId(owner)).contains(household);
        String stored =
                jdbcClient
                        .sql("select time_zone from households where id = :id")
                        .param("id", household)
                        .query(String.class)
                        .single();
        assertThat(stored).isEqualTo("America/Vancouver");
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

    // The household's answer: any current member saying they own no home. Someone outside it
    // doesn't answer for it.
    @Test
    void aHouseholdOwnsNoHomeWhenAnyMemberSaysSo() {
        UUID admin = TestOwner.create(jdbcClient);
        UUID household = TestOwner.householdOf(jdbcClient, admin);
        UUID member = TestOwner.addMember(jdbcClient, household, "member@example.com", "Member");
        UUID stranger = TestOwner.createPerson(jdbcClient, "stranger@example.com", "Stranger");
        users.setOwnsNoHome(stranger, true);
        assertThat(users.householdOwnsNoHome(household)).isFalse();

        users.setOwnsNoHome(member, true);
        assertThat(users.householdOwnsNoHome(household)).isTrue();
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
