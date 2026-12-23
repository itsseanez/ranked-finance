package com.rankedfinance.households;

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
        assertThat(found).isEqualTo(new Household(id, "The Rivers", null, "CAD"));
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

    @Test
    void listsEveryId() {
        UUID a = households.create("A", "USD");
        UUID b = households.create("B", "USD");

        assertThat(households.allIds()).contains(a, b);
    }
}
