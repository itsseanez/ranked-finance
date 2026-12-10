package com.rankedfinance.sync.plaid;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

/**
 * Plaid's JSON API over Spring's {@code RestClient} (ADR 0018). One method per endpoint we use.
 * {@code RestClient} is Spring's HTTP client, roughly {@code fetch} with a fluent builder.
 *
 * <p>The client id and secret travel in headers only. We read each response as text and parse it
 * with our own mapper so money arrives as exact {@code BigDecimal}s. Forced refresh and
 * live-balance endpoints are deliberately absent (see CLAUDE.md).
 */
class PlaidClient {

    /** The only version Plaid publishes; pinned so a Plaid change can't alter responses. */
    static final String PLAID_VERSION = "2020-09-14";

    private final RestClient rest;
    private final JsonMapper json =
            JsonMapper.builder()
                    .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                    .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                    .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .changeDefaultPropertyInclusion(
                            incl -> incl.withValueInclusion(JsonInclude.Include.NON_NULL))
                    .build();

    PlaidClient(RestClient.Builder builder, PlaidProperties props) {
        String host = "production".equalsIgnoreCase(props.env()) ? "production" : "sandbox";
        this.rest =
                builder.baseUrl("https://" + host + ".plaid.com")
                        .defaultHeader("PLAID-CLIENT-ID", props.clientId())
                        .defaultHeader("PLAID-SECRET", props.secret())
                        .defaultHeader("Plaid-Version", PLAID_VERSION)
                        .build();
    }

    PlaidJson.LinkTokenCreateResponse linkTokenCreate(PlaidJson.LinkTokenCreateRequest request) {
        return post("/link/token/create", request, PlaidJson.LinkTokenCreateResponse.class);
    }

    PlaidJson.PublicTokenExchangeResponse publicTokenExchange(String publicToken) {
        return post(
                "/item/public_token/exchange",
                new PlaidJson.PublicTokenExchangeRequest(publicToken),
                PlaidJson.PublicTokenExchangeResponse.class);
    }

    PlaidJson.ItemGetResponse itemGet(String accessToken) {
        return post(
                "/item/get",
                new PlaidJson.AccessTokenRequest(accessToken),
                PlaidJson.ItemGetResponse.class);
    }

    PlaidJson.InstitutionsGetByIdResponse institutionsGetById(String institutionId) {
        return post(
                "/institutions/get_by_id",
                new PlaidJson.InstitutionsGetByIdRequest(
                        institutionId, List.of("US", "CA"), new PlaidJson.InstitutionOptions(true)),
                PlaidJson.InstitutionsGetByIdResponse.class);
    }

    PlaidJson.AccountsGetResponse accountsGet(String accessToken) {
        return post(
                "/accounts/get",
                new PlaidJson.AccessTokenRequest(accessToken),
                PlaidJson.AccountsGetResponse.class);
    }

    PlaidJson.LiabilitiesResponse liabilitiesGet(String accessToken) {
        return post(
                "/liabilities/get",
                new PlaidJson.AccessTokenRequest(accessToken),
                PlaidJson.LiabilitiesResponse.class);
    }

    /** {@code cursor} is null for the first run. {@code count} is 1 to 500. */
    PlaidJson.TransactionsSyncResponse transactionsSync(
            String accessToken, String cursor, int count) {
        return post(
                "/transactions/sync",
                new PlaidJson.TransactionsSyncRequest(accessToken, cursor, count),
                PlaidJson.TransactionsSyncResponse.class);
    }

    PlaidJson.ItemRemoveResponse itemRemove(String accessToken) {
        return post(
                "/item/remove",
                new PlaidJson.AccessTokenRequest(accessToken),
                PlaidJson.ItemRemoveResponse.class);
    }

    PlaidJson.WebhookVerificationKeyGetResponse webhookVerificationKeyGet(String keyId) {
        return post(
                "/webhook_verification_key/get",
                new PlaidJson.WebhookVerificationKeyGetRequest(keyId),
                PlaidJson.WebhookVerificationKeyGetResponse.class);
    }

    private <T> T post(String path, Object body, Class<T> responseType) {
        String requestBody = json.writeValueAsString(body);
        try {
            return rest.post()
                    .uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    // Bytes, not a String: RestClient logs a String body at DEBUG, and these
                    // bodies carry access tokens.
                    .body(requestBody.getBytes(StandardCharsets.UTF_8))
                    .exchange(
                            (request, response) ->
                                    read(
                                            response.getStatusCode(),
                                            new String(
                                                    response.getBody().readAllBytes(),
                                                    StandardCharsets.UTF_8),
                                            responseType));
        } catch (ResourceAccessException e) {
            // Timeouts and connection failures. The cause can name the host, never a secret.
            throw new PlaidUnavailableException("Plaid is unreachable", e);
        }
    }

    private <T> T read(HttpStatusCode status, String body, Class<T> responseType)
            throws IOException {
        try {
            if (status.is2xxSuccessful()) {
                return json.readValue(body, responseType);
            }
            PlaidJson.PlaidError error = parseError(body);
            if (error != null && error.errorCode() != null) {
                throw new PlaidApiException(
                        status.value(), error.errorType(), error.errorCode(), error.requestId());
            }
        } catch (JacksonException e) {
            throw new PlaidUnavailableException("Plaid sent a response we could not read", e);
        }
        if (status.is5xxServerError()) {
            throw new PlaidUnavailableException("Plaid failed with HTTP " + status.value(), null);
        }
        throw new PlaidApiException(status.value(), null, null, null);
    }

    private PlaidJson.PlaidError parseError(String body) {
        try {
            return body.isBlank() ? null : json.readValue(body, PlaidJson.PlaidError.class);
        } catch (JacksonException e) {
            return null;
        }
    }
}
