package com.rankedfinance.sync;

/** The short-lived token the frontend opens Plaid Link with. */
public record LinkTokenResponse(String linkToken) {}
