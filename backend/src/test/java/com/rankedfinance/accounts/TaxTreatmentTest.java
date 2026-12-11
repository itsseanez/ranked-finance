package com.rankedfinance.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;

class TaxTreatmentTest {

    @ParameterizedTest
    @CsvSource({
        "roth, roth",
        "roth 401k, roth",
        "ROTH, roth",
        "401k, pre_tax",
        "403B, pre_tax",
        "457b, pre_tax",
        "ira, pre_tax",
        "sep ira, pre_tax",
        "simple ira, pre_tax",
        "keogh, pre_tax",
        "pension, pre_tax",
        "profit sharing plan, pre_tax",
        "thrift savings plan, pre_tax",
        "brokerage, ",
        "checking, ",
        "retirement, "
    })
    void rothSubtypesMapToRothAndTaxDeferredOnesToPreTax(String subtype, String expected) {
        assertThat(TaxTreatment.fromSubtype(subtype)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullSource
    void noSubtypeMapsToNull(String subtype) {
        assertThat(TaxTreatment.fromSubtype(subtype)).isNull();
    }

    @ParameterizedTest
    @CsvSource({
        "RETIREMENT, , pre_tax",
        "RETIREMENT, roth, roth",
        "RETIREMENT, pre_tax, pre_tax",
        "INVESTMENT, , ",
        "INVESTMENT, roth, ",
        "CASH, , "
    })
    void theEffectiveValueDefaultsByKindAndIsNullOutsideRetirement(
            AccountKind kind, String stored, String expected) {
        assertThat(TaxTreatment.effective(kind, stored)).isEqualTo(expected);
    }
}
