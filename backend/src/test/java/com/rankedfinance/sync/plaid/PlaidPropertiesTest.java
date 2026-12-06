package com.rankedfinance.sync.plaid;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.sync.DataProvider;
import com.rankedfinance.sync.EncryptionProperties;
import java.time.Clock;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.client.RestClient;

class PlaidPropertiesTest {

    private static final String SECRET = "made-up-secret-0123456789";
    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

    // A tiny Spring context with only Plaid's configuration and what it needs; no database.
    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withUserConfiguration(Config.class)
                    .withBean(Clock.class, Clock::systemUTC)
                    .withBean(RestClient.Builder.class, RestClient::builder)
                    .withPropertyValues("app.encryption.key-version=1");

    @Configuration
    @EnableConfigurationProperties({PlaidProperties.class, EncryptionProperties.class})
    @Import(PlaidConfig.class)
    static class Config {}

    private static String[] configured(String... more) {
        String[] base = {
            "app.plaid.client-id=client-id-123",
            "app.plaid.secret=" + SECRET,
            "app.plaid.env=sandbox",
            "app.plaid.webhook-url=https://example.test/api/v1/webhooks/plaid",
            "app.encryption.key=" + KEY
        };
        String[] all = new String[base.length + more.length];
        System.arraycopy(base, 0, all, 0, base.length);
        System.arraycopy(more, 0, all, base.length, more.length);
        return all;
    }

    @Test
    void fullyConfiguredPlaidCreatesTheProvider() {
        runner.withPropertyValues(configured())
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(context).hasSingleBean(DataProvider.class);
                            assertThat(context.getBean(DataProvider.class).id()).isEqualTo("plaid");
                        });
    }

    @Test
    void productionNeedsTheAllowFlag() {
        runner.withPropertyValues(configured("app.plaid.env=production"))
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues(
                        configured("app.plaid.env=production", "app.plaid.allow-production=true"))
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void unknownEnvironmentIsRejected() {
        runner.withPropertyValues("app.plaid.env=development")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void webhookUrlIsRequiredWhenConfigured() {
        runner.withPropertyValues(configured("app.plaid.webhook-url="))
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void encryptionKeyIsRequiredWhenConfigured() {
        runner.withPropertyValues(configured("app.encryption.key="))
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            assertThat(context.getStartupFailure())
                                    .rootCause()
                                    .hasMessageContaining("ENCRYPTION_KEY");
                        });
    }

    @Test
    void itemLimitMustBePositive() {
        runner.withPropertyValues(configured("app.plaid.item-limit=0"))
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void unconfiguredPlaidNeedsNothing() {
        runner.withPropertyValues("app.plaid.env=production", "app.plaid.allow-production=true")
                .run(context -> assertThat(context).hasNotFailed());
        runner.run(
                context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(DataProvider.class);
                    assertThat(context.getBean(PlaidProperties.class).configured()).isFalse();
                });
        // Only one of the two credentials is still unconfigured.
        runner.withPropertyValues("app.plaid.client-id=client-id-123")
                .run(context -> assertThat(context).doesNotHaveBean(DataProvider.class));
    }

    @Test
    void secretIsNeverInToString() {
        var props =
                new PlaidProperties(
                        "client-id-123", SECRET, "sandbox", false, "https://x", null, null);
        assertThat(props.toString()).doesNotContain(SECRET);
    }

    @Test
    void failedStartupNeverPrintsTheSecret() {
        runner.withPropertyValues(configured("app.plaid.webhook-url="))
                .run(
                        context -> {
                            Throwable cause = context.getStartupFailure();
                            while (cause != null) {
                                assertThat(String.valueOf(cause.getMessage()))
                                        .doesNotContain(SECRET);
                                cause = cause.getCause();
                            }
                        });
    }
}
