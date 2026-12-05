package com.rankedfinance.sync;

/** {@code "reconnect"} repairs a broken login; {@code "add_accounts"} picks more accounts. */
public record LinkTokenRequest(String mode) {}
