package com.rankedfinance.sync;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Plaid's webhook. There is no session or CSRF token here (SecurityConfig): the signature, checked
 * by the provider, is the only credential. It is not part of the public API spec.
 */
@RestController
@RequestMapping("/api/v1/webhooks")
@Hidden
public class WebhookController {

    static final int MAX_BODY_BYTES = 65_536;
    private static final String SIGNATURE_HEADER = "Plaid-Verification";

    private final ObjectProvider<DataProvider> providers;
    private final WebhookEvents events;

    public WebhookController(ObjectProvider<DataProvider> providers, WebhookEvents events) {
        this.providers = providers;
        this.events = events;
    }

    @PostMapping("/plaid")
    ResponseEntity<Void> plaid(HttpServletRequest request) {
        DataProvider plaid =
                providers
                        .orderedStream()
                        .filter(p -> WebhookEvents.PROVIDER.equals(p.id()))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new ApiException(
                                                ErrorCode.PROVIDER_NOT_CONFIGURED,
                                                "Plaid is not set up on this server."));
        byte[] body = readBody(request);
        String signature = request.getHeader(SIGNATURE_HEADER);
        Map<String, String> headers =
                signature == null ? Map.of() : Map.of(SIGNATURE_HEADER, signature);

        Optional<ProviderEvent> event;
        try {
            event = plaid.parseWebhook(body, headers);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Webhook body is not valid.");
        }
        events.handle(
                event.orElseThrow(
                        () ->
                                new ApiException(
                                        ErrorCode.UNAUTHENTICATED,
                                        "Webhook signature is not valid.")));
        return ResponseEntity.ok().build();
    }

    // Reads one byte past the limit and no more, so a huge body is never held in memory.
    private static byte[] readBody(HttpServletRequest request) {
        try {
            byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
            if (body.length > MAX_BODY_BYTES) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "Webhook body is too large.");
            }
            return body;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
