package com.rankedfinance.categories;

import java.util.UUID;

/** A tag as a transaction shows it. {@code color} is a key of {@link TagPalette}. */
public record TagChip(UUID id, String name, String color) {}
