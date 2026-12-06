package com.rankedfinance.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DebtTypeTest {

    @ParameterizedTest
    @CsvSource(
            nullValues = "null",
            value = {
                "credit, credit card, CARD",
                "credit, null, CARD",
                "loan, mortgage, MORTGAGE",
                "loan, home equity, MORTGAGE",
                "loan, auto, AUTO",
                "loan, student, STUDENT",
                "loan, personal, OTHER",
                "loan, null, OTHER",
                "null, null, OTHER",
                "depository, checking, OTHER"
            })
    void fromProvider(String rawType, String rawSubtype, DebtType expected) {
        assertThat(DebtType.fromProvider(rawType, rawSubtype)).isEqualTo(expected);
    }
}
