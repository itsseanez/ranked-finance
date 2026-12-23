package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, MerchantLogoRepository.class, UserRepository.class})
class MerchantLogoRepositoryTest {

    static final Instant T1 = Instant.parse("2026-12-01T10:00:00Z");
    static final Instant T2 = Instant.parse("2026-12-05T10:00:00Z");

    @Autowired MerchantLogoRepository logos;
    @Autowired JdbcClient jdbc;

    UUID owner;

    @BeforeEach
    void setUp() {
        // The household's id; every logo belongs to a household.
        owner = TestOwner.householdOf(jdbc, TestOwner.create(jdbc));
        TestHousehold.enter(owner);
    }

    private UUID idOf(UUID householdId, String key) {
        return jdbc.sql(
                        "select id from merchant_logos where household_id = :u and merchant_key = :k")
                .param("u", householdId)
                .param("k", key)
                .query(UUID.class)
                .single();
    }

    @Test
    void saveThenReadBack() {
        logos.save(owner, "KROGER", new byte[] {1, 2, 3}, "#cc0000", T1);

        assertThat(logos.image(owner, idOf(owner, "KROGER"))).contains(new byte[] {1, 2, 3});
        assertThat(logos.attempts(owner, List.of("KROGER")))
                .containsEntry("KROGER", new MerchantLogoRepository.Attempt(T1, true));
    }

    @Test
    void saveTwiceUpdatesInPlace() {
        logos.save(owner, "KROGER", new byte[] {1}, "#cc0000", T1);
        UUID id = idOf(owner, "KROGER");

        logos.save(owner, "KROGER", new byte[] {9}, "#00cc00", T2);

        assertThat(idOf(owner, "KROGER")).isEqualTo(id);
        assertThat(logos.image(owner, id)).contains(new byte[] {9});
        assertThat(logos.attempts(owner, List.of("KROGER")))
                .containsEntry("KROGER", new MerchantLogoRepository.Attempt(T2, true));
        assertThat(jdbc.sql("select count(*) from merchant_logos").query(Long.class).single())
                .isEqualTo(1L);
    }

    @Test
    void merchantLogosArePerHousehold() {
        UUID other =
                TestOwner.householdOf(
                        jdbc, TestOwner.createPerson(jdbc, "other@example.com", "Other"));
        logos.save(owner, "KROGER", new byte[] {1}, null, T1);
        UUID ownersLogo = idOf(owner, "KROGER");

        TestHousehold.run(
                other,
                () -> {
                    // Another household neither reads this household's image nor counts its
                    // tries...
                    assertThat(logos.image(other, ownersLogo)).isEmpty();
                    assertThat(logos.attempts(other, List.of("KROGER"))).isEmpty();

                    // ...and keeps its own row for the same merchant.
                    logos.save(other, "KROGER", new byte[] {2}, null, T2);
                    assertThat(logos.image(other, idOf(other, "KROGER"))).contains(new byte[] {2});
                });
        assertThat(logos.image(owner, ownersLogo)).contains(new byte[] {1});
    }

    @Test
    void failedRowHasNoImage() {
        logos.save(owner, "KROGER", null, null, T1);

        assertThat(logos.image(owner, idOf(owner, "KROGER"))).isEmpty();
        assertThat(logos.attempts(owner, List.of("KROGER")))
                .containsEntry("KROGER", new MerchantLogoRepository.Attempt(T1, false));
    }

    @Test
    void attemptsOnlyForThisHousehold() {
        UUID other = UUID.randomUUID();
        logos.save(owner, "KROGER", null, null, T1);

        assertThat(logos.attempts(other, List.of("KROGER"))).isEmpty();
        assertThat(logos.attempts(owner, List.of("KROGER", "TARGET"))).containsOnlyKeys("KROGER");
    }

    @Test
    void savingAFailureKeepsAStoredImage() {
        logos.save(owner, "KROGER", new byte[] {1, 2}, "#cc0000", T1);

        logos.save(owner, "KROGER", null, null, T2);

        assertThat(logos.image(owner, idOf(owner, "KROGER"))).contains(new byte[] {1, 2});
        assertThat(
                        jdbc.sql("select tile_color from merchant_logos where household_id = :u")
                                .param("u", owner)
                                .query(String.class)
                                .single())
                .isEqualTo("#cc0000");
        assertThat(logos.attempts(owner, List.of("KROGER")))
                .containsEntry("KROGER", new MerchantLogoRepository.Attempt(T2, true));
    }
}
