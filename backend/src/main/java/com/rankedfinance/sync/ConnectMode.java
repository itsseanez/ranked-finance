package com.rankedfinance.sync;

/** Which connect flow to start: a new connection, a repaired login, or picking more accounts. */
public sealed interface ConnectMode {

    record New() implements ConnectMode {}

    record Reconnect(ProviderCredential credential) implements ConnectMode {}

    record AddAccounts(ProviderCredential credential) implements ConnectMode {}
}
