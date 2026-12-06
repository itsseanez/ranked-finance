package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.accounts.DebtType;
import java.math.BigDecimal;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class CardDebtTest {

    private static BigDecimal d(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private record Row(
            String name,
            DebtType type,
            String balance,
            boolean paysInFull,
            String statement,
            String payment,
            String interest,
            boolean expected) {}

    private static Stream<Arguments> rows() {
        return Stream.of(
                        new Row(
                                "aCardPaidInFullIsNotDebt",
                                DebtType.CARD,
                                "900.00",
                                false,
                                "1200.00",
                                "1200.00",
                                "0.00",
                                false),
                        new Row(
                                "aCardPaidShortIsDebt",
                                DebtType.CARD,
                                "900.00",
                                false,
                                "1200.00",
                                "1199.99",
                                "0.00",
                                true),
                        new Row(
                                "interestChargedMeansDebt",
                                DebtType.CARD,
                                "900.00",
                                false,
                                "1200.00",
                                "1200.00",
                                "4.12",
                                true),
                        new Row(
                                "noStatementDataCountsAsDebt",
                                DebtType.CARD,
                                "900.00",
                                false,
                                null,
                                null,
                                null,
                                true),
                        new Row(
                                "onlyHalfTheStatementDataCountsAsNone",
                                DebtType.CARD,
                                "900.00",
                                false,
                                "1200.00",
                                null,
                                "0.00",
                                true),
                        new Row(
                                "theSwitchMakesAHandEnteredCardNotDebt",
                                DebtType.CARD,
                                "900.00",
                                true,
                                null,
                                null,
                                null,
                                false),
                        new Row(
                                "theSwitchBeatsStatementData",
                                DebtType.CARD,
                                "900.00",
                                true,
                                "1200.00",
                                "10.00",
                                "4.12",
                                false),
                        new Row(
                                "aLoanWithABalanceIsAlwaysDebt",
                                DebtType.AUTO,
                                "900.00",
                                true,
                                "1200.00",
                                "1200.00",
                                "0.00",
                                true),
                        new Row(
                                "aMortgageWithABalanceIsDebt",
                                DebtType.MORTGAGE,
                                "900.00",
                                false,
                                null,
                                null,
                                null,
                                true),
                        new Row(
                                "aZeroBalanceIsNeverDebt",
                                DebtType.CARD,
                                "0.00",
                                false,
                                null,
                                null,
                                null,
                                false),
                        new Row(
                                "aNegativeBalanceIsNeverDebt",
                                DebtType.OTHER,
                                "-5.00",
                                false,
                                null,
                                null,
                                null,
                                false))
                .map(r -> Arguments.of(r.name(), r));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    void isDebt(String name, Row r) {
        assertThat(
                        CardDebt.isDebt(
                                r.type(),
                                d(r.balance()),
                                r.paysInFull(),
                                d(r.statement()),
                                d(r.payment()),
                                d(r.interest())))
                .isEqualTo(r.expected());
    }
}
