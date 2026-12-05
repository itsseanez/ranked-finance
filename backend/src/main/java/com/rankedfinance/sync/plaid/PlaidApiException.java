package com.rankedfinance.sync.plaid;

/**
 * Plaid answered with an error body. Keeps the codes and the request id (useful when asking Plaid
 * support) but never Plaid's {@code error_message}, which can echo institution details.
 */
class PlaidApiException extends RuntimeException {

    private final int status;
    private final String errorType;
    private final String errorCode;
    private final String requestId;

    PlaidApiException(int status, String errorType, String errorCode, String requestId) {
        super(
                "Plaid returned HTTP "
                        + status
                        + " "
                        + errorType
                        + "/"
                        + errorCode
                        + " (request_id="
                        + requestId
                        + ")");
        this.status = status;
        this.errorType = errorType;
        this.errorCode = errorCode;
        this.requestId = requestId;
    }

    int status() {
        return status;
    }

    String errorType() {
        return errorType;
    }

    String errorCode() {
        return errorCode;
    }

    String requestId() {
        return requestId;
    }
}
