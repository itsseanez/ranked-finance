package com.rankedfinance.sync;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.Role;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bank connections of the current household: link, repair, and remove. CSRF-protected, and guests
 * can only read (SecurityConfig).
 */
@RestController
@RequestMapping("/api/v1/connections")
class ConnectionController {

    private final ConnectionService service;

    ConnectionController(ConnectionService service) {
        this.service = service;
    }

    @GetMapping
    ConnectionsResponse list(CurrentUser user) {
        return service.list(user.householdId(), user.id());
    }

    /**
     * The bank's logo, as an image the page can put in an img tag. The browser may keep it for a
     * day; it is private to the signed-in person.
     */
    @GetMapping("/{id}/logo")
    ResponseEntity<byte[]> logo(CurrentUser user, @PathVariable UUID id) {
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
                .body(service.logo(user.householdId(), user.id(), id));
    }

    @PostMapping("/link-token")
    LinkTokenResponse newLinkToken(CurrentUser user) {
        return service.newLinkToken(user.id());
    }

    @PostMapping("/{id}/link-token")
    LinkTokenResponse linkToken(
            CurrentUser user, @PathVariable UUID id, @RequestBody LinkTokenRequest r) {
        return service.linkToken(user.householdId(), user.id(), id, r);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    LinkedConnectionResponse exchange(CurrentUser user, @Valid @RequestBody ExchangeRequest r) {
        return service.exchange(user.householdId(), user.id(), r);
    }

    @PostMapping("/{id}/reconnected")
    ConnectionResponse reconnected(CurrentUser user, @PathVariable UUID id) {
        return service.reconnected(user.householdId(), user.id(), id);
    }

    /**
     * {@code accounts=keep} (the default) keeps them as manual; {@code close} also closes them;
     * {@code delete} deletes them permanently.
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disconnect(
            CurrentUser user,
            @PathVariable UUID id,
            // @Parameter/@Schema only describe the value in the OpenAPI spec (so the generated
            // type is "keep" | "close" | "delete"); the check below is what enforces it.
            @Parameter(
                            schema =
                                    @Schema(
                                            allowableValues = {"keep", "close", "delete"},
                                            defaultValue = "keep"))
                    @RequestParam(defaultValue = "keep")
                    String accounts) {
        DisconnectAccounts mode =
                DisconnectAccounts.fromParam(accounts)
                        .orElseThrow(
                                () ->
                                        ApiException.invalidField(
                                                "accounts", "Use keep, close, or delete."));
        service.disconnect(user.householdId(), user.id(), user.role() == Role.ADMIN, id, mode);
    }
}
