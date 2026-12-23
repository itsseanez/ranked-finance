package com.rankedfinance.sync;

/**
 * {@code "reconnect"} repairs a broken login; {@code "add_accounts"} picks more accounts. With
 * {@code add_accounts}, visibility is what the accounts picked get: "shared" (the default when
 * absent) or "private" ("Keep this account private"). Reconnect ignores it.
 */
public record LinkTokenRequest(String mode, String visibility) {}
