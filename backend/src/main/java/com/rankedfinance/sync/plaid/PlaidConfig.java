package com.rankedfinance.sync.plaid;

import com.rankedfinance.sync.DataProvider;
import com.rankedfinance.sync.EncryptionProperties;
import java.time.Clock;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.web.client.RestClient;

/**
 * Creates the Plaid {@link DataProvider} bean, but only when Plaid is configured. Services take an
 * {@code ObjectProvider<DataProvider>} (Spring's "maybe there's a bean", like an optional import),
 * so an install without Plaid starts and simply offers no bank linking.
 *
 * <p>The {@code RestClient.Builder} is Spring Boot's auto-configured one (a fresh copy per
 * injection). Its connect and read timeouts come from {@code spring.http.clients.*} in
 * application.yaml, so tests can still bind a {@code MockRestServiceServer} to it.
 */
@Configuration
class PlaidConfig {

    @Bean
    @Conditional(PlaidConfigured.class)
    DataProvider plaidDataProvider(
            RestClient.Builder restClientBuilder,
            PlaidProperties props,
            EncryptionProperties encryption,
            Clock clock) {
        if (!encryption.hasKey()) {
            // Plaid access tokens are stored encrypted (ADR 0016); refuse to start without the key.
            throw new IllegalStateException(
                    "ENCRYPTION_KEY is required when PLAID_CLIENT_ID and PLAID_SECRET are set");
        }
        var client = new PlaidClient(restClientBuilder, props);
        var verifier = new PlaidWebhookVerifier(new PlaidVerificationKeys(client, clock), clock);
        return new PlaidDataProvider(client, props, verifier, new PlaidWebhookParser());
    }

    /**
     * A {@code Condition} decides at startup whether a bean is created, like a feature flag read
     * from the environment. This one binds {@code app.plaid.*} the same way the properties record
     * is filled and asks it whether Plaid is configured.
     */
    static class PlaidConfigured implements Condition {

        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return Binder.get(context.getEnvironment())
                    .bind("app.plaid", PlaidProperties.class)
                    .map(PlaidProperties::configured)
                    .orElse(false);
        }
    }
}
