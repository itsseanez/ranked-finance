package com.rankedfinance.categories;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Merchant logo settings from {@code app.merchant-logos.*} (MERCHANT_LOGO_HOSTS in
 * application.yaml). Logos are downloaded only from these https hosts; an empty or missing list
 * allows nothing.
 */
@ConfigurationProperties("app.merchant-logos")
public record MerchantLogoProperties(List<String> allowedHosts) {}
