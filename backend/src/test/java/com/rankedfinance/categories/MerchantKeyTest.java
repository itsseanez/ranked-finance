package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MerchantKeyTest {

    @Test
    void squarePrefixAndStoreNumberAreRemoved() {
        assertThat(MerchantKey.of("SQ *BLUE BOTTLE #123", "ignored")).isEqualTo("BLUE BOTTLE");
        assertThat(MerchantKey.of("Trader Joe's 552", "x")).isEqualTo("TRADER JOE S");
    }

    @Test
    void descriptionIsUsedWhenThereIsNoMerchant() {
        assertThat(MerchantKey.of(null, "Debit Card Purchase Chipotle")).isEqualTo("CHIPOTLE");
    }

    @Test
    void punctuationBecomesSpaces() {
        assertThat(MerchantKey.of("AT&T *BILL.PAY/NOW", "")).isEqualTo("AT&T BILL PAY NOW");
    }

    @Test
    void sameMerchantDifferentStoresGetOneKey() {
        assertThat(MerchantKey.of("SHELL OIL 57444", ""))
                .isEqualTo(MerchantKey.of("SHELL OIL 12093", ""));
    }
}
