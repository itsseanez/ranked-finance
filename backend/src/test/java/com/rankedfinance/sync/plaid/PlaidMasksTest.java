package com.rankedfinance.sync.plaid;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PlaidMasksTest {

    @Test
    void fourDigitsKept() {
        assertThat(PlaidMasks.normalize("0000")).isEqualTo("0000");
    }

    @Test
    void lettersKept() {
        assertThat(PlaidMasks.normalize("ab12")).isEqualTo("ab12");
    }

    @Test
    void nullStaysNull() {
        assertThat(PlaidMasks.normalize(null)).isNull();
    }

    @Test
    void fiveCharactersBecomeNull() {
        assertThat(PlaidMasks.normalize("12345")).isNull();
    }

    @Test
    void symbolsBecomeNull() {
        assertThat(PlaidMasks.normalize("**34")).isNull();
    }
}
