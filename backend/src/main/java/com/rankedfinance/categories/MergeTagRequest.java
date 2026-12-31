package com.rankedfinance.categories;

import java.util.UUID;

/** The tag that takes over the merged one's transactions and rules. */
public record MergeTagRequest(UUID targetTagId) {}
