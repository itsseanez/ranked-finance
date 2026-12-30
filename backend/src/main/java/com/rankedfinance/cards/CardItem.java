package com.rankedfinance.cards;

/** One card's place on a page: its position in the list is its order, and it may be hidden. */
public record CardItem(String key, boolean hidden) {}
