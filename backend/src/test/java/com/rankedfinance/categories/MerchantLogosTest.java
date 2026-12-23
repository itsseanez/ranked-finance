package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.sync.MerchantLogosOffered.OfferedLogo;
import com.rankedfinance.user.UserRepository;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Each logo saves in its own transaction, which commits on its own connection. So the test runs
 * outside a test transaction (a user row inserted inside one would be invisible to those saves) and
 * cleans up after itself.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({
    TestcontainersConfiguration.class,
    MerchantLogosTest.Config.class,
    MerchantLogos.class,
    MerchantLogoRepository.class,
    UserRepository.class
})
class MerchantLogosTest {

    static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    /** The outside-world boundary: records the URLs it is asked for and returns canned bytes. */
    static class FakeDownloader extends LogoDownloader {
        final List<String> fetched = new ArrayList<>();
        Optional<byte[]> response = Optional.empty();
        String throwOn;
        String interruptOn;

        FakeDownloader() {
            super(new MerchantLogoProperties(List.of()));
        }

        @Override
        public Optional<byte[]> fetch(String url) {
            fetched.add(url);
            if (url.equals(throwOn)) {
                throw new IllegalStateException("boom");
            }
            if (url.equals(interruptOn)) {
                // What LogoDownloader does when shutdownNow() interrupts the worker.
                Thread.currentThread().interrupt();
                return Optional.empty();
            }
            return response;
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        FakeDownloader downloader() {
            return new FakeDownloader();
        }

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired MerchantLogos service;
    @Autowired MerchantLogoRepository logos;
    @Autowired FakeDownloader downloader;
    @Autowired JdbcClient jdbc;

    UUID owner;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        owner = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, owner));
        downloader.fetched.clear();
        downloader.throwOn = null;
        downloader.interruptOn = null;
        downloader.response = Optional.of(png(4, 4));
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private static byte[] png(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                image.setRGB(x, y, new Color(0xcc, 0, 0).getRGB());
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    private static OfferedLogo offer(String merchant, String url) {
        return new OfferedLogo(merchant, null, url);
    }

    private record Row(boolean hasImage, String color, Instant attemptedAt) {}

    private Row row(String key) {
        return jdbc.sql(
                        "select image is not null as has_image, tile_color, attempted_at"
                                + " from merchant_logos where household_id = :u and merchant_key = :k")
                .param("u", TestOwner.householdOf(jdbc, owner))
                .param("k", key)
                .query(
                        (rs, n) ->
                                new Row(
                                        rs.getBoolean("has_image"),
                                        rs.getString("tile_color"),
                                        rs.getTimestamp("attempted_at").toInstant()))
                .single();
    }

    @Test
    void offersForTheSameMerchantDownloadOnce() {
        service.store(
                TestOwner.householdOf(jdbc, owner),
                List.of(
                        offer("KROGER #123", "https://logo.test/a.png"),
                        offer("KROGER #456", "https://logo.test/b.png"),
                        offer("Kroger", "https://logo.test/c.png")));

        assertThat(downloader.fetched).containsExactly("https://logo.test/a.png");
    }

    @Test
    void downloadsAtMostOneHundredPerEvent() {
        List<OfferedLogo> offers = new ArrayList<>();
        for (int i = 0; i < 150; i++) {
            offers.add(
                    offer(
                            "Shop"
                                    + "x".repeat(i % 7)
                                    + " "
                                    + (char) ('A' + i % 26)
                                    + (char) ('A' + i / 26),
                            "https://logo.test/" + i + ".png"));
        }

        service.store(TestOwner.householdOf(jdbc, owner), offers);

        assertThat(downloader.fetched).hasSize(100);
    }

    @Test
    void failedLogoIsRetriedOnlyAfterThirtyDays() {
        logos.save(
                TestOwner.householdOf(jdbc, owner),
                "KROGER",
                null,
                null,
                NOW.minus(Duration.ofDays(29)));
        service.store(
                TestOwner.householdOf(jdbc, owner),
                List.of(offer("Kroger", "https://logo.test/a.png")));
        assertThat(downloader.fetched).isEmpty();

        logos.save(
                TestOwner.householdOf(jdbc, owner),
                "KROGER",
                null,
                null,
                NOW.minus(Duration.ofDays(31)));
        service.store(
                TestOwner.householdOf(jdbc, owner),
                List.of(offer("Kroger", "https://logo.test/a.png")));
        assertThat(downloader.fetched).hasSize(1);
    }

    @Test
    void storedLogoIsNotFetchedAgain() {
        service.store(
                TestOwner.householdOf(jdbc, owner),
                List.of(offer("Kroger", "https://logo.test/a.png")));
        service.store(
                TestOwner.householdOf(jdbc, owner),
                List.of(offer("Kroger", "https://logo.test/a.png")));

        assertThat(downloader.fetched).hasSize(1);
    }

    @Test
    void storedLogoIsNotFetchedAgainAfterThirtyDays() {
        logos.save(
                TestOwner.householdOf(jdbc, owner),
                "KROGER",
                png(4, 4),
                "#cc0000",
                NOW.minus(Duration.ofDays(31)));

        service.store(
                TestOwner.householdOf(jdbc, owner),
                List.of(offer("Kroger", "https://logo.test/a.png")));

        assertThat(downloader.fetched).isEmpty();
        assertThat(row("KROGER").hasImage()).isTrue();
    }

    @Test
    void shutdownMidBatchSavesNothingForTheInterruptedAndLaterMerchants() {
        downloader.interruptOn = "https://logo.test/b.png";
        try {
            service.store(
                    TestOwner.householdOf(jdbc, owner),
                    List.of(
                            offer("Kroger", "https://logo.test/a.png"),
                            offer("Target", "https://logo.test/b.png"),
                            offer("Costco", "https://logo.test/c.png")));
        } finally {
            Thread.interrupted(); // clear the flag so it doesn't leak into other tests
        }

        assertThat(row("KROGER").hasImage()).isTrue();
        assertThat(downloader.fetched).doesNotContain("https://logo.test/c.png");
        assertThat(jdbc.sql("select count(*) from merchant_logos").query(Long.class).single())
                .isEqualTo(1L);
    }

    @Test
    void notAPngImageIsStoredAsAFailure() {
        downloader.response =
                Optional.of(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2});

        service.store(
                TestOwner.householdOf(jdbc, owner),
                List.of(offer("Kroger", "https://logo.test/a.png")));

        Row row = row("KROGER");
        assertThat(row.hasImage()).isFalse();
        assertThat(row.attemptedAt()).isEqualTo(NOW);
    }

    @Test
    void oversizedDimensionsAreStoredAsAFailure() {
        downloader.response = Optional.of(png(2000, 10));

        service.store(
                TestOwner.householdOf(jdbc, owner),
                List.of(offer("Kroger", "https://logo.test/a.png")));

        Row row = row("KROGER");
        assertThat(row.hasImage()).isFalse();
        assertThat(row.color()).isNull();
        assertThat(row.attemptedAt()).isEqualTo(NOW);
    }

    @Test
    void failedDownloadIsStoredAsAFailure() {
        downloader.response = Optional.empty();

        service.store(
                TestOwner.householdOf(jdbc, owner),
                List.of(offer("Kroger", "https://logo.test/a.png")));

        assertThat(row("KROGER").hasImage()).isFalse();
    }

    @Test
    void savesTheTileColor() {
        service.store(
                TestOwner.householdOf(jdbc, owner),
                List.of(offer("Kroger", "https://logo.test/a.png")));

        Row row = row("KROGER");
        assertThat(row.hasImage()).isTrue();
        assertThat(row.color()).isEqualTo("#cc0000");
    }

    @Test
    void oneFailingMerchantDoesNotStopTheRest() {
        downloader.throwOn = "https://logo.test/a.png";

        service.store(
                TestOwner.householdOf(jdbc, owner),
                List.of(
                        offer("Kroger", "https://logo.test/a.png"),
                        offer("Target", "https://logo.test/b.png")));

        assertThat(row("TARGET").hasImage()).isTrue();
    }
}
