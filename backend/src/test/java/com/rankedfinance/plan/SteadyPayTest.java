package com.rankedfinance.plan;

import static com.rankedfinance.plan.IncomeSourceBuilder.source;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.plan.SteadyPay.ShiftPay;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class SteadyPayTest {

    private static BigDecimal d(String s) {
        return new BigDecimal(s);
    }

    private static List<BigDecimal> amounts(String... values) {
        return Arrays.stream(values).map(BigDecimal::new).toList();
    }

    private static IncomeSource paid(PaySchedule schedule, String amount) {
        return source().pays(IncomeType.HOURLY, schedule, amount).build();
    }

    @Test
    void aMonthCountsTheFewestPaydaysItCanHave() {
        assertThat(SteadyPay.monthlyAmount(paid(PaySchedule.WEEKLY, "600.00")))
                .isEqualTo(d("2400.00"));
        assertThat(SteadyPay.monthlyAmount(paid(PaySchedule.BIWEEKLY, "4600.00")))
                .isEqualTo(d("9200.00"));
        assertThat(SteadyPay.monthlyAmount(paid(PaySchedule.SEMIMONTHLY, "2500.5")))
                .isEqualTo(d("5001.00"));
        assertThat(SteadyPay.monthlyAmount(paid(PaySchedule.MONTHLY, "5000.00")))
                .isEqualTo(d("5000.00"));
        assertThat(SteadyPay.monthlyAmount(paid(PaySchedule.IRREGULAR, "900.00")))
                .isEqualTo(d("900.00"));
    }

    @Test
    void theTotalLeavesOutInactiveSources() {
        assertThat(
                        SteadyPay.totalMonthly(
                                List.of(
                                        paid(PaySchedule.WEEKLY, "600.00"),
                                        source().build(),
                                        source().inactive().build())))
                .isEqualTo(d("6400.00"));
        assertThat(SteadyPay.totalMonthly(List.of())).isEqualTo(d("0.00"));
    }

    // docs/design.md: a bartender averaging $750 a week, ranging $520 to $980, is planned at about
    // $600.
    @Test
    void variablePayIsPlannedAtTheSlowerWeeks() {
        assertThat(
                        SteadyPay.variableSteadyAmount(
                                amounts(
                                        "980", "520", "910", "600", "750", "840", "560", "790",
                                        "700", "860", "640", "850")))
                // Sorted, a quarter of the way along 12 values is 2.75 places in: 600 + 0.75 x 40.
                .isEqualTo(d("630.00"));
    }

    @Test
    void theLowerQuartileInterpolatesBetweenNeighbors() {
        assertThat(SteadyPay.variableSteadyAmount(amounts("500"))).isEqualTo(d("500.00"));
        assertThat(SteadyPay.variableSteadyAmount(amounts("200", "100"))).isEqualTo(d("125.00"));
        assertThat(SteadyPay.variableSteadyAmount(amounts("5", "1", "4", "2", "3")))
                .isEqualTo(d("2.00"));
        // 0.01 + 0.25 x 0.02 = 0.015, rounded half up.
        assertThat(SteadyPay.variableSteadyAmount(amounts("0.01", "0.03"))).isEqualTo(d("0.02"));
    }

    @Test
    void fixedPayIsPlannedAtTheMedian() {
        assertThat(SteadyPay.fixedSteadyAmount(amounts("2000", "2050", "1990")))
                .isEqualTo(d("2000.00"));
        assertThat(SteadyPay.fixedSteadyAmount(amounts("2000.01", "2000.00")))
                .isEqualTo(d("2000.01"));
    }

    @Test
    void anEnteredShiftAmountIsUsedAsIsWhateverTheType() {
        assertThat(SteadyPay.effectiveShiftPay(source().extraShift("212.50").build()))
                .contains(new ShiftPay(d("212.50"), false));
    }

    @Test
    void aMissingShiftAmountIsEstimatedFromThePlannedPay() {
        assertThat(shift(PaySchedule.WEEKLY, "612.00")).contains(new ShiftPay(d("122.00"), true));
        assertThat(shift(PaySchedule.BIWEEKLY, "1255.00"))
                .contains(new ShiftPay(d("126.00"), true));
        assertThat(shift(PaySchedule.SEMIMONTHLY, "1100.00"))
                .contains(new ShiftPay(d("100.00"), true));
        assertThat(shift(PaySchedule.MONTHLY, "2200.00")).contains(new ShiftPay(d("100.00"), true));
        assertThat(shift(PaySchedule.IRREGULAR, "3.00")).contains(new ShiftPay(d("1.00"), true));
    }

    @Test
    void aSalaryWithNoShiftAmountHasNoShifts() {
        assertThat(SteadyPay.effectiveShiftPay(source().build())).isEmpty();
        assertThat(
                        SteadyPay.effectiveShiftPay(
                                source().pays(IncomeType.COMMISSION, PaySchedule.MONTHLY, "900")
                                        .build()))
                .isEmpty();
    }

    @Test
    void perDiemNeverHasShiftPayAndGigIsOptIn() {
        assertThat(
                        SteadyPay.effectiveShiftPay(
                                source().pays(IncomeType.PER_DIEM, PaySchedule.BIWEEKLY, "900")
                                        .build()))
                .isEmpty();
        assertThat(
                        SteadyPay.effectiveShiftPay(
                                source().pays(IncomeType.PER_DIEM, PaySchedule.BIWEEKLY, "900")
                                        .extraShift("200.00")
                                        .build()))
                .isEmpty();
        assertThat(
                        SteadyPay.effectiveShiftPay(
                                source().pays(IncomeType.GIG, PaySchedule.WEEKLY, "500").build()))
                .isEmpty();
        assertThat(
                        SteadyPay.effectiveShiftPay(
                                source().pays(IncomeType.GIG, PaySchedule.WEEKLY, "500")
                                        .extraShift("95.00")
                                        .build()))
                .contains(new ShiftPay(d("95.00"), false));
    }

    private static java.util.Optional<ShiftPay> shift(PaySchedule schedule, String planned) {
        return SteadyPay.effectiveShiftPay(paid(schedule, planned));
    }
}
