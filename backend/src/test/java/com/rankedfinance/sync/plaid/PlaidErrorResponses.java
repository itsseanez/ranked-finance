package com.rankedfinance.sync.plaid;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import com.rankedfinance.sync.ProviderCredential;
import com.rankedfinance.sync.ProviderException;
import java.time.Clock;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Runs the real {@link PlaidDataProvider} against one canned Plaid error, so tests outside this
 * package can see which {@link ProviderException} Plaid's answer turns into.
 */
public final class PlaidErrorResponses {

    private PlaidErrorResponses() {}

    /**
     * The exception {@code disconnect} throws when {@code /item/remove} answers with this error.
     */
    public static ProviderException fromDisconnect(
            HttpStatus status, String errorType, String errorCode) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://sandbox.plaid.com/item/remove"))
                .andRespond(
                        withStatus(status)
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(errorBody(errorType, errorCode)));
        var props =
                new PlaidProperties(
                        "client-id-123",
                        "made-up-secret",
                        "sandbox",
                        false,
                        "https://example.test/api/v1/webhooks/plaid",
                        null,
                        null);
        var provider =
                new PlaidDataProvider(
                        new PlaidClient(builder, props),
                        props,
                        new PlaidWebhookVerifier(kid -> Optional.empty(), Clock.systemUTC()),
                        new PlaidWebhookParser());
        try {
            provider.disconnect(new ProviderCredential("access-sandbox-made-up-token"));
        } catch (ProviderException e) {
            return e;
        }
        throw new AssertionError("disconnect did not fail");
    }

    static String errorBody(String errorType, String errorCode) {
        return """
                {"error_type": "%s", "error_code": "%s", "error_message": "made-up message",
                 "display_message": null, "request_id": "req-err-x"}
                """
                .formatted(errorType, errorCode);
    }
}
