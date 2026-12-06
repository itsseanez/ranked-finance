package com.rankedfinance.accounts;

/** What account health needs to know about a connection, without depending on the sync package. */
public record ConnectionFlags(
        String status, boolean disconnectSoon, boolean newAccountsAvailable) {}
