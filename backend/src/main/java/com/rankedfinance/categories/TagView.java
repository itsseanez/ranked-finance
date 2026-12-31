package com.rankedfinance.categories;

import java.util.UUID;

/**
 * A tag as Settings lists it. {@code transactionCount} counts only transactions the viewer sees:
 * those on shared accounts and on their own private ones.
 */
public record TagView(UUID id, String name, String color, int transactionCount) {}
