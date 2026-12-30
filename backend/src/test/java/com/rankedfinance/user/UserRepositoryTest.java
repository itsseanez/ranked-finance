package com.rankedfinance.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestcontainersConfiguration;
import java.math.BigDecimal;
import java.util.List;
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

    // The database no longer allows only one user (households can have several), so the
    // owner-only rule lives in the repository.
    @Test
    void findOrCreateOwnerNeverAddsASecondUserEvenWithTheIndexGone() {
        users.findOrCreateOwner("owner@example.com", "Owner");

        assertThat(users.findOrCreateOwner("second@example.com", "Second")).isEmpty();
        assertThat(users.count()).isEqualTo(1);
    }

    @Test
    void remembersTheCurrentHousehold() {
        UUID owner = users.createOwner("owner@example.com", "Owner").id();
        UUID household = new HouseholdRepository(jdbcClient).create("H", "CAD");

        users.setCurrentHousehold(owner, household);

        assertThat(users.currentHouseholdId(owner)).contains(household);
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

    // One query reads several people's About you (household details, peer stats); someone with
    // nothing filled in comes back EMPTY, and an unknown id is simply missing.
    @Test
    void aboutYouForReadsMany() {
        UUID ann = users.createPerson("ann@example.com", "Ann");
        UUID pat = users.createPerson("pat@example.com", "Pat");
        UUID kim = users.createPerson("kim@example.com", "Kim");
        users.setAboutYou(ann, new AboutYou(1980, "female", "partner", new BigDecimal("85000.5")));
        users.setAboutYou(pat, new AboutYou(1999, null, "parents", null));

        var about = users.aboutYouFor(List.of(ann, pat, kim, UUID.randomUUID()));

        assertThat(about)
                .hasSize(3)
                .containsEntry(
                        ann, new AboutYou(1980, "female", "partner", new BigDecimal("85000.50")))
                .containsEntry(pat, new AboutYou(1999, null, "parents", null))
                .containsEntry(kim, AboutYou.EMPTY);
        assertThat(users.aboutYou(ann).orElseThrow().grossIncomeYearly())
                .isEqualTo(new BigDecimal("85000.50"));
        assertThat(users.aboutYouFor(List.of())).isEmpty();
    }
}
