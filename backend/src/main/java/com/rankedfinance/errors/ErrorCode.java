package com.rankedfinance.errors;

import com.fasterxml.jackson.annotation.JsonValue;
import org.springframework.http.HttpStatus;

/**
 * Every machine-readable {@code error} code the API sends (ADR 0014). Codes are only ever added,
 * never renamed or removed; a new one ships with its message in the frontend's lib/errors.ts.
 */
public enum ErrorCode {
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "unauthenticated"),
    SETUP_INCOMPLETE(HttpStatus.FORBIDDEN, "setup_incomplete"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "forbidden"),
    SETUP_CLOSED(HttpStatus.FORBIDDEN, "setup_closed"),
    INVALID_SETUP_CODE(HttpStatus.UNAUTHORIZED, "invalid_setup_code"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "not_found"),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "validation_failed"),
    CONFLICT(HttpStatus.CONFLICT, "conflict"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "method_not_allowed"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "internal_error"),
    // Shipped in 0.1.0, so kept (codes are never removed).
    LAST_PASSKEY(HttpStatus.CONFLICT, "last_passkey"),
    OWNER_MISMATCH(HttpStatus.CONFLICT, "owner_mismatch"),
    PROVIDER_NOT_CONFIGURED(HttpStatus.NOT_FOUND, "provider_not_configured"),
    CONNECTION_LIMIT_REACHED(HttpStatus.CONFLICT, "connection_limit_reached"),
    DUPLICATE_CONNECTION(HttpStatus.CONFLICT, "duplicate_connection"),
    PROVIDER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "provider_unavailable"),
    LINK_FAILED(HttpStatus.BAD_GATEWAY, "link_failed"),
    // Households (5H): a signed-in person with no household can only create one or join one.
    NO_HOUSEHOLD(HttpStatus.CONFLICT, "no_household"),
    // The person's membership in the session's household ended; the session moved elsewhere.
    HOUSEHOLD_ACCESS_ENDED(HttpStatus.FORBIDDEN, "household_access_ended"),
    // An invite link that is unknown, expired, used, or revoked: one code, so a failure never says
    // whether the token existed.
    INVITE_INVALID(HttpStatus.BAD_REQUEST, "invite_invalid"),
    // An invite opened while signed in as a different person than the one joining.
    SIGN_OUT_FIRST(HttpStatus.CONFLICT, "sign_out_first"),
    // Too many failed attempts from this client; try again later.
    TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "too_many_attempts"),
    // The household relies on the account (its emergency fund, a goal, ...), so it can't be made
    // private or moved until it is unlinked there; the detail names what holds it.
    ACCOUNT_IN_USE(HttpStatus.CONFLICT, "account_in_use"),
    // Every household keeps an admin: its last one can't be demoted or removed, or leave while
    // anyone else is in it (they make someone else admin first, or, alone, delete the household).
    LAST_ADMIN(HttpStatus.CONFLICT, "last_admin");

    private final HttpStatus status;
    private final String code;

    ErrorCode(HttpStatus status, String code) {
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    /** The code as it appears in JSON. */
    @JsonValue
    public String code() {
        return code;
    }

    /**
     * The code for a failure that only has a status (Boot's /error, a ResponseStatusException, a
     * Spring MVC exception).
     */
    static ErrorCode forStatus(int status) {
        return switch (status) {
            case 400 -> VALIDATION_FAILED;
            case 401 -> UNAUTHENTICATED;
            case 403 -> FORBIDDEN;
            case 404 -> NOT_FOUND;
            case 405 -> METHOD_NOT_ALLOWED;
            default -> INTERNAL_ERROR;
        };
    }
}
