package com.rankedfinance.categories;

/** A new tag. {@code color} is a {@link TagPalette} key; without one the next color is picked. */
public record CreateTagRequest(String name, String color) {}
