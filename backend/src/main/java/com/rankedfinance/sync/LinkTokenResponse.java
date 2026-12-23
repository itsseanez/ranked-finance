package com.rankedfinance.sync;

/** The short-lived token the frontend opens Plaid Link with. */
public record LinkTokenResponse(String linkToken) {

    // Spring MVC logs response bodies at DEBUG; keep the token out of the logs.
    @Override
    public String toString() {
        return "LinkTokenResponse[linkToken=<redacted>]";
    }
}
