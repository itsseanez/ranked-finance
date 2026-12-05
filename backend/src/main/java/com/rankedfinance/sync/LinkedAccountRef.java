package com.rankedfinance.sync;

/** An open linked account on a connection that isn't removed, for {@link DuplicateItemCheck}. */
public record LinkedAccountRef(String institutionId, String name, String mask) {}
