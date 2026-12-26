package com.rankedfinance.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestcontainersConfiguration;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    TestcontainersConfiguration.class,
    HouseholdRepository.class,
    MembershipRepository.class,
    UserRepository.class
})
class HouseholdRepositoryTest {

    @Autowired HouseholdRepository households;
    @Autowired MembershipRepository memberships;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;

    @Test
    void createsAndFindsAHouseholdWithNoTimeZoneYet() {
        UUID id = households.create("The Rivers", "CAD");

        Household found = households.find(id).orElseThrow();
        assertThat(found).isEqualTo(new Household(id, "The Rivers", null, "CAD", "CA"));
        assertThat(households.find(UUID.randomUUID())).isEmpty();
    }

    @Test
    void renamesAndSetsTheTimeZone() {
        UUID id = households.create("Old", "USD");

        households.rename(id, "New");
        households.setTimeZone(id, "America/Vancouver");

        Household found = households.find(id).orElseThrow();
        assertThat(found.name()).isEqualTo("New");
        assertThat(found.timeZone()).isEqualTo(ZoneId.of("America/Vancouver"));
    }

    // design.md: the time zone is set from the first admin's browser at first sign-in. Until then,
    // "today" uses the zone the users column used to default to.
    @Test
    void anUnsetTimeZoneReadsAsNewYork() {
        UUID id = households.create("New", "USD");

        assertThat(households.timeZone(id)).isEqualTo(ZoneId.of("America/New_York"));
    }

    // "I don't own my home" is the household's one answer (V40), as its one rank reads it.
    @Test
    void ownsNoHomeDefaultsToFalseAndCanBeSet() {
        UUID id = households.create("H", "USD");
        UUID other = households.create("Other", "USD");
        assertThat(households.ownsNoHome(id)).isFalse();

        households.setOwnsNoHome(id, true);
        assertThat(households.ownsNoHome(id)).isTrue();
        assertThat(households.ownsNoHome(other)).isFalse();

        households.setOwnsNoHome(id, false);
        assertThat(households.ownsNoHome(id)).isFalse();
    }

    @Test
    void listsEveryId() {
        UUID a = households.create("A", "USD");
        UUID b = households.create("B", "USD");

        assertThat(households.allIds()).contains(a, b);
    }

    private UUID person(String email, String name) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into users (id, email, display_name) values (:id, :email, :name)")
                .param("id", id)
                .param("email", email)
                .param("name", name)
                .update();
        return id;
    }

    private void joinedDaysAgo(UUID household, UUID person, int days) {
        jdbc.sql(
                        "update household_members set joined_at = now() - make_interval(days => :d)"
                                + " where household_id = :h and user_id = :u")
                .param("d", days)
                .param("h", household)
                .param("u", person)
                .update();
    }

    // Who decides the comparison: admins and members with their About you, oldest membership
    // first. Guests own no money here, and other households' people never appear.
    @Test
    void comparisonPeopleAreAdminsAndMembersOldestFirst() {
        UUID id = households.create("H", "USD");
        UUID other = households.create("Other", "USD");
        UUID ann = person("ann@example.com", "Ann");
        UUID sam = person("sam@example.com", "Sam");
        UUID gil = person("gil@example.com", "Gil");
        UUID zed = person("zed@example.com", "Zed");
        memberships.add(id, ann, Role.ADMIN);
        memberships.add(id, sam, Role.MEMBER);
        memberships.add(id, gil, Role.GUEST);
        memberships.add(other, zed, Role.ADMIN);
        joinedDaysAgo(id, sam, 3);
        joinedDaysAgo(id, ann, 1);
        AboutYou samsAbout = new AboutYou(1980, "male", "partner", new BigDecimal("80000.00"));
        users.setAboutYou(sam, samsAbout);
        users.setAboutYou(gil, new AboutYou(1950, null, null, null));

        List<ComparisonPerson> people = households.comparisonPeople(id);

        assertThat(people)
                .containsExactly(
                        new ComparisonPerson(sam, "Sam", Role.MEMBER, samsAbout),
                        new ComparisonPerson(ann, "Ann", Role.ADMIN, AboutYou.EMPTY));
        assertThat(households.comparisonPeople(UUID.randomUUID())).isEmpty();
    }
}
