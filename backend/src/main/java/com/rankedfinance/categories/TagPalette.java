package com.rankedfinance.categories;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * The fixed colors a tag can have, as keys: the frontend draws each one ({@code TAG_COLORS} in
 * {@code lib/tags.ts}) with enough contrast in light and dark. A test on each side pins this list,
 * so change both together; never remove a key, since stored tags use it.
 */
public final class TagPalette {

    public static final List<String> COLORS =
            List.of(
                    "slate", "gold", "emerald", "teal", "sky", "blue", "indigo", "violet", "pink",
                    "rose", "orange", "amber");

    private TagPalette() {}

    public static boolean isValid(String color) {
        return color != null && COLORS.contains(color);
    }

    /**
     * The color for a tag made without one: the least used so far, first in the palette's order.
     */
    public static String next(Collection<String> used) {
        return COLORS.stream()
                .min(Comparator.comparingInt((String color) -> Collections.frequency(used, color)))
                .orElseThrow();
    }
}
