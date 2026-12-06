package com.rankedfinance.accounts;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.math.BigDecimal;
import java.util.Optional;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * RentCast's value estimate (GET /avm/value). RentCast covers US addresses. The key goes in a
 * header only; neither it nor the address is logged or put in an error message.
 *
 * <p>{@code @Conditional(KeySet.class)} creates this bean only when the key is non-blank (an unset
 * environment variable binds as an empty string), like a feature flag read from the environment.
 */
@Component
@Conditional(RentCastPropertyValuer.KeySet.class)
public class RentCastPropertyValuer implements PropertyValuer {

    /**
     * True when {@code app.rentcast.api-key} holds a non-blank value. It reads the key as a plain
     * value, never as part of an expression, so no character in it can break startup or end up in
     * an error message.
     */
    static class KeySet implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return Binder.get(context.getEnvironment())
                    .bind("app.rentcast.api-key", String.class)
                    .map(key -> !key.isBlank())
                    .orElse(false);
        }
    }

    static final String UNAVAILABLE = "The home value lookup isn't available right now.";

    private final RestClient rest;
    // Decimals read as BigDecimal so money stays exact.
    private final JsonMapper json =
            JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    public RentCastPropertyValuer(RestClient.Builder builder, RentCastProperties props) {
        this.rest =
                builder.baseUrl(props.baseUrl()).defaultHeader("X-Api-Key", props.apiKey()).build();
    }

    @Override
    public Optional<PropertyEstimate> estimate(String address) {
        String body;
        try {
            // The {address} template variable is URL-encoded by RestClient.
            body =
                    rest.get()
                            .uri(
                                    u ->
                                            u.path("/avm/value")
                                                    .queryParam("address", "{a}")
                                                    .build(address))
                            .exchange(
                                    (request, response) -> {
                                        HttpStatusCode status = response.getStatusCode();
                                        if (status.value() == 404) {
                                            return null;
                                        }
                                        if (!status.is2xxSuccessful()) {
                                            throw unavailable();
                                        }
                                        return new String(
                                                response.getBody().readAllBytes(),
                                                java.nio.charset.StandardCharsets.UTF_8);
                                    });
        } catch (ResourceAccessException e) {
            throw unavailable();
        }
        if (body == null) {
            return Optional.empty();
        }
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (RuntimeException e) {
            throw unavailable();
        }
        BigDecimal price = decimal(root.get("price"));
        if (price == null) {
            return Optional.empty();
        }
        BigDecimal low = decimal(root.get("priceRangeLow"));
        BigDecimal high = decimal(root.get("priceRangeHigh"));
        return Optional.of(new PropertyEstimate(price, low, high));
    }

    private static BigDecimal decimal(JsonNode node) {
        return node == null || !node.isNumber() ? null : node.decimalValue();
    }

    // No cause is attached: it could carry the request URL, which holds the address.
    private static ApiException unavailable() {
        return new ApiException(ErrorCode.PROVIDER_UNAVAILABLE, UNAVAILABLE);
    }
}
