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

    // accounts.apr allows 0 to 100; one odd value from Plaid must not fail the whole sync. No APR
    // means the owner is asked for it.
    @ParameterizedTest
    @CsvSource({"-0.01", "100.001", "150", "2499"})
    void outOfRangeAprIsDropped(String in) {
        assertThat(PlaidMoney.apr(new BigDecimal(in))).isNull();
    }

    @ParameterizedTest
    @CsvSource({"0, 0.000", "100, 100.000", "100.0004, 100.000"})
    void aprAtTheEdgesIsKept(String in, String expected) {
        assertThat(PlaidMoney.apr(new BigDecimal(in))).isEqualTo(new BigDecimal(expected));
    }

    @Test
    void nullStaysNull() {
        assertThat(PlaidMoney.cents(null)).isNull();
        assertThat(PlaidMoney.apr(null)).isNull();
    }
}
