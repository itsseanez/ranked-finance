package com.rankedfinance.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class IncomeEnumsTest {

    @Test
    void typesRoundTripThroughTheirKeys() {
        assertThat(Arrays.stream(IncomeType.values()).map(IncomeType::key))
                .containsExactly(
                        "salary", "hourly", "tips", "commission", "per_diem", "gig", "other");
        for (IncomeType type : IncomeType.values()) {
            assertThat(IncomeType.of(type.key())).isEqualTo(type);
        }
    }

    @Test
    void unknownKeysAreRefused() {
        for (String key : new String[] {null, "", "Salary", "SALARY", "per diem", "wages"}) {
            assertThatThrownBy(() -> IncomeType.of(key))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        for (String key : new String[] {null, "", "Weekly", "daily"}) {
            assertThatThrownBy(() -> PaySchedule.of(key))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void onlySalaryIsFixedAndExtraWorkFollowsTheType() {
        assertThat(Arrays.stream(IncomeType.values()).filter(t -> !t.isVariable()))
                .containsExactly(IncomeType.SALARY);
        assertThat(Arrays.stream(IncomeType.values()).filter(IncomeType::supportsExtraWork))
                .containsExactly(IncomeType.HOURLY, IncomeType.TIPS);
        assertThat(Arrays.stream(IncomeType.values()).filter(IncomeType::allowsExtraWork))
                .containsExactly(
                        IncomeType.SALARY,
                        IncomeType.HOURLY,
                        IncomeType.TIPS,
                        IncomeType.COMMISSION,
                        IncomeType.GIG,
                        IncomeType.OTHER);
    }

    @Test
    void schedulesCountTheFewestPaydaysAMonthCanHave() {
        for (PaySchedule schedule : PaySchedule.values()) {
            assertThat(PaySchedule.of(schedule.key())).isEqualTo(schedule);
        }
        assertThat(PaySchedule.WEEKLY.steadyPeriodsPerMonth()).isEqualTo(4);
        assertThat(PaySchedule.BIWEEKLY.steadyPeriodsPerMonth()).isEqualTo(2);
        assertThat(PaySchedule.SEMIMONTHLY.steadyPeriodsPerMonth()).isEqualTo(2);
        assertThat(PaySchedule.MONTHLY.steadyPeriodsPerMonth()).isEqualTo(1);
        assertThat(PaySchedule.IRREGULAR.steadyPeriodsPerMonth()).isEqualTo(1);
    }
}
