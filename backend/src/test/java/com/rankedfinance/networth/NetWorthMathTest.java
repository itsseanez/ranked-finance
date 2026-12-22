package com.rankedfinance.networth;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class NetWorthMathTest {

    @Test
    void debtsAreSubtracted() {
        assertThat(NetWorthMath.signed("debt", new BigDecimal("300.00")))
                .isEqualByComparingTo("-300.00");
    }

    @Test
    void assetKindsAreAdded() {
        assertThat(NetWorthMath.signed("cash", new BigDecimal("5.00"))).isEqualByComparingTo("5");
        assertThat(NetWorthMath.signed("property", new BigDecimal("5.00")))
                .isEqualByComparingTo("5");
    }
}
