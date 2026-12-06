package com.rankedfinance.categories;

/** What needs the owner's review: uncategorized rows, and outflows with a transfer suggestion. */
public record ReviewCountResponse(int uncategorized, int transfers) {}
