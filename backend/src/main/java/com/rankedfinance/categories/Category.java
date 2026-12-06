package com.rankedfinance.categories;

import java.util.UUID;

/** A category, or a group when {@code parentId} is null. A category's kind repeats its group's. */
public record Category(
        UUID id, String key, String name, UUID parentId, CategoryKind kind, int position) {

    public static final String UNCATEGORIZED_KEY = "uncategorized";
}
