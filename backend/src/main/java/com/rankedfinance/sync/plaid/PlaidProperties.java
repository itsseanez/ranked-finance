package com.rankedfinance.sync.plaid;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Plaid settings from {@code app.plaid.*} (environment variables in application.yaml).
 * {@code @Validated} makes Spring refuse to start when a check below fails. Plaid is optional: with
 * no client id or secret, nothing else is required. The encryption-key check lives in {@link
 * PlaidConfig} because it reads another properties object.
 *
 * <p>The checks are boolean methods so a failed start never prints a value, and {@code toString()}
 * hides the secret so a logged properties object never leaks it.
 */
@ConfigurationProperties("app.plaid")
@Validated
public record PlaidProperties(
        String clientId,
        String secret,
        String env,
        boolean allowProduction,
        String webhookUrl,
        String redirectUri,
        @Positive Integer itemLimit) {

    /** True when both the client id and the secret are set. */
    public boolean configured() {
        return isSet(clientId) && isSet(secret);
    }

    @AssertTrue(message = "PLAID_ENV must be sandbox or production")
    boolean isEnvKnown() {
        return env == null || env.isBlank() || isSandbox() || isProduction();
    }

    @AssertTrue(message = "PLAID_ENV=production also needs PLAID_ALLOW_PRODUCTION=true")
    boolean isProductionAllowed() {
        return !isProduction() || allowProduction;
    }

    @AssertTrue(
            message = "PLAID_WEBHOOK_URL is required when PLAID_CLIENT_ID and PLAID_SECRET are set")
    boolean isWebhookUrlSetWhenConfigured() {
        return !configured() || isSet(webhookUrl);
    }

    private boolean isSandbox() {
        return "sandbox".equalsIgnoreCase(env);
    }

    private boolean isProduction() {
        return "production".equalsIgnoreCase(env);
    }

    private static boolean isSet(String value) {
        return value != null && !value.isBlank();
    }

    @Override
    public String toString() {
        return "PlaidProperties[clientId="
                + clientId
                + ", secret="
                + (isSet(secret) ? "<set>" : "<unset>")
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
