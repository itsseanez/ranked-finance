package com.rankedfinance.categories;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Maps a provider's own categories to ours. Data lives in {@code categories/provider-map.json}. */
public final class ProviderCategoryMap {

    public record ProviderMap(Map<String, String> defaults, Map<String, String> overrides) {}

    private static final String RESOURCE = "/categories/provider-map.json";
    private static final String PAYMENT_RECEIVED = "transfer.payment_received";

    private final Map<String, ProviderMap> providers;

    public ProviderCategoryMap(Map<String, ProviderMap> providers) {
        this.providers = providers;
    }

    public static ProviderCategoryMap load() {
        try (InputStream in = ProviderCategoryMap.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Missing classpath resource " + RESOURCE);
            }
            return new ProviderCategoryMap(
                    JsonMapper.builder()
                            .build()
                            .readValue(in, new TypeReference<Map<String, ProviderMap>>() {}));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** {@code providerCategory} is stored as {@code PRIMARY/DETAILED}. */
    public Optional<String> categoryKey(
            String provider, String providerCategory, boolean moneyInOnDebtAccount) {
        ProviderMap map = provider == null ? null : providers.get(provider);
        if (map == null || providerCategory == null || providerCategory.isBlank()) {
            return Optional.empty();
        }
        int slash = providerCategory.indexOf('/');
        String primary = slash < 0 ? providerCategory : providerCategory.substring(0, slash);
        String detailed = slash < 0 ? null : providerCategory.substring(slash + 1);
        if (moneyInOnDebtAccount
                && (primary.equals("LOAN_PAYMENTS") || primary.equals("TRANSFER_IN"))) {
            return Optional.of(PAYMENT_RECEIVED);
        }
        String key = detailed == null ? null : map.overrides().get(detailed);
        if (key == null) {
            key = map.defaults().get(primary);
        }
        return Optional.ofNullable(key);
    }
}
