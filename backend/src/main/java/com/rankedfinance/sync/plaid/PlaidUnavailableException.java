package com.rankedfinance.sync.plaid;

/** Plaid could not be reached or failed without an error body: a timeout, I/O error, or 5xx. */
class PlaidUnavailableException extends RuntimeException {

    PlaidUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
