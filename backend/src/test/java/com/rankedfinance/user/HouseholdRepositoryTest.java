package com.rankedfinance.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestcontainersConfiguration;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, HouseholdRepository.class})
class HouseholdRepositoryTest {

    @Autowired HouseholdRepository households;

    @Test
    void createsAndFindsAHouseholdWithNoTimeZoneYet() {
        UUID id = households.create("The Rivers", "CAD");

        Household found = households.find(id).orElseThrow();
        assertThat(found).isEqualTo(new Household(id, "The Rivers", null, "CAD", "CA", null));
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
}
