package com.rankedfinance.sync;

/** A new account left out because it isn't in the home currency. */
public record SkippedAccount(String name, String currency) {}
