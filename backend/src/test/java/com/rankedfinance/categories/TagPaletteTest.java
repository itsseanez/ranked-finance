package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TagPaletteTest {

    /** The same list as in the frontend's {@code lib/tags.test.ts}; change both together. */
    @Test
    void thePaletteMatchesTheFrontends() {
        assertThat(TagPalette.COLORS)
                .containsExactly(
                        "slate", "gold", "emerald", "teal", "sky", "blue", "indigo", "violet",
                        "pink", "rose", "orange", "amber");
    }

    @Test
    void theNextColorIsTheLeastUsed() {
        assertThat(TagPalette.next(List.of())).isEqualTo("slate");
        assertThat(TagPalette.next(List.of("slate", "emerald"))).isEqualTo("gold");
        List<String> all = new ArrayList<>(TagPalette.COLORS);
        all.add("slate");
        assertThat(TagPalette.next(all)).isEqualTo("gold");
    }

    @Test
    void onlyPaletteKeysAreValid() {
        assertThat(TagPalette.isValid("teal")).isTrue();
        assertThat(TagPalette.isValid("Teal")).isFalse();
        assertThat(TagPalette.isValid("#ff0000")).isFalse();
        assertThat(TagPalette.isValid(null)).isFalse();
    }
}
