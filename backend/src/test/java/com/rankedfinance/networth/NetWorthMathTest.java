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
    void assetKindsAreAddedAndGrouped() {
        assertThat(NetWorthMath.signed("cash", new BigDecimal("5.00"))).isEqualByComparingTo("5");
        assertThat(NetWorthMath.signed("property", new BigDecimal("5.00")))
                .isEqualByComparingTo("5");
        assertThat(NetWorthMath.group("cash")).isEqualTo("cash");
        assertThat(NetWorthMath.group("property")).isEqualTo("property");
        assertThat(NetWorthMath.group("other_asset")).isEqualTo("property");
        assertThat(NetWorthMath.group("hsa")).isEqualTo("investments");
        assertThat(NetWorthMath.group("crypto")).isEqualTo("investments");
        assertThat(NetWorthMath.group("investment")).isEqualTo("investments");
        assertThat(NetWorthMath.group("retirement")).isEqualTo("investments");
        assertThat(NetWorthMath.group("debt")).isEqualTo("liabilities");
    }
}
