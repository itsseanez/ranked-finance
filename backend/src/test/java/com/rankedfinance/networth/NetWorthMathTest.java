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
        assertThat(NetWorthMath.group("cash", null)).isEqualTo("cash");
        assertThat(NetWorthMath.group("property", null)).isEqualTo("property");
        assertThat(NetWorthMath.group("other_asset", null)).isEqualTo("property");
        assertThat(NetWorthMath.group("hsa", null)).isEqualTo("investments");
        assertThat(NetWorthMath.group("crypto", null)).isEqualTo("investments");
        assertThat(NetWorthMath.group("investment", null)).isEqualTo("investments");
        assertThat(NetWorthMath.group("retirement", null)).isEqualTo("investments");
    }

    @Test
    void debtsSplitByType() {
        assertThat(NetWorthMath.group("debt", "card")).isEqualTo("credit_cards");
        assertThat(NetWorthMath.group("debt", "mortgage")).isEqualTo("loans");
        assertThat(NetWorthMath.group("debt", null)).isEqualTo("loans");
    }
}
