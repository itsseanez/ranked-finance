package com.rankedfinance.sync.plaid;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PlaidMoneyTest {

    @ParameterizedTest
    @CsvSource({
        "12.205, 12.20",
        "12.215, 12.22",
        "23631.9805, 23631.98",
        "483.2307484, 483.23",
        "12.202726, 12.20"
    })
    void roundsHalfEven(String in, String expected) {
        assertThat(PlaidMoney.cents(new BigDecimal(in))).isEqualTo(new BigDecimal(expected));
    }

    @Test
    void aprRoundsToThreePlaces() {
        assertThat(PlaidMoney.apr(new BigDecimal("24.9995"))).isEqualTo(new BigDecimal("25.000"));
    }

    @Test
    void nullStaysNull() {
        assertThat(PlaidMoney.cents(null)).isNull();
        assertThat(PlaidMoney.apr(null)).isNull();
    }
}
