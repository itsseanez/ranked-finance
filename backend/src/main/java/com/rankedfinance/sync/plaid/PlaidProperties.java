package com.rankedfinance.sync.plaid;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Plaid settings from {@code app.plaid.*} (environment variables in application.yaml). Task 5 adds
 * the startup checks.
 *
 * <p>{@code toString()} hides the secret so a logged properties object never leaks it.
 */
@ConfigurationProperties("app.plaid")
public record PlaidProperties(
        String clientId,
        String secret,
        String env,
        boolean allowProduction,
        String webhookUrl,
        String redirectUri,
        Integer itemLimit) {

    @Override
    public String toString() {
        return "PlaidProperties[clientId="
                + clientId
                + ", secret="
                + (secret == null || secret.isBlank() ? "<unset>" : "<set>")
                + ", env="
                + env
                + ", allowProduction="
                + allowProduction
                + ", webhookUrl="
                + webhookUrl
                + ", redirectUri="
                + redirectUri
                + ", itemLimit="
                + itemLimit
                + "]";
    }
}
