package com.rankedfinance.accounts;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * RentCast settings from {@code app.rentcast.*} (RENTCAST_API_KEY in application.yaml). Home lookup
 * by address is off when no key is set. {@code toString()} hides the key.
 */
@ConfigurationProperties("app.rentcast")
public record RentCastProperties(
        String apiKey, @DefaultValue("https://api.rentcast.io/v1") String baseUrl) {

    public boolean configured() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override
    public String toString() {
        return "RentCastProperties[apiKey=" + (configured() ? "****" : "unset") + "]";
    }
}
