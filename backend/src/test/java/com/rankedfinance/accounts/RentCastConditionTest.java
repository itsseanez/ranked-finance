package com.rankedfinance.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.client.RestClient;

/** The valuer exists exactly when a key is set, whatever characters the key holds. */
class RentCastConditionTest {

    // A tiny Spring context with only the valuer and what it needs; no database.
    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withUserConfiguration(Config.class)
                    .withBean(RestClient.Builder.class, RestClient::builder);

    @Configuration
    @EnableConfigurationProperties(RentCastProperties.class)
    @Import(RentCastPropertyValuer.class)
    static class Config {}

    @Test
    void aKeyWithAQuoteStartsTheValuer() {
        runner.withPropertyValues("app.rentcast.api-key=made-up'key")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(context).hasSingleBean(PropertyValuer.class);
                        });
    }

    @Test
    void aBlankKeyMeansNoValuer() {
        runner.withPropertyValues("app.rentcast.api-key=  ")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(context).doesNotHaveBean(PropertyValuer.class);
                        });
    }

    @Test
    void noKeyMeansNoValuer() {
        runner.run(
                context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(PropertyValuer.class);
                });
    }
}
