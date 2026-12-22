package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ReportRangeTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

    @Test
    void defaultIsTheLast12WholeMonths() {
        for (String value : new String[] {null, "", "  ", "last_12_months"}) {
            ReportRange range = ReportRange.parse(value, TODAY);
            assertThat(range.key()).isEqualTo("last_12_months");
            assertThat(range.from()).isEqualTo(LocalDate.of(2025, 12, 1));
            assertThat(range.to()).isEqualTo(LocalDate.of(2026, 11, 30));
            assertThat(range.months()).hasSize(12);
        }
    }

    @Test
    void thisMonthStartsOnTheUsersFirst() {
        ReportRange range = ReportRange.parse("this_month", LocalDate.of(2026, 12, 1));
        assertThat(range.from()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(range.to()).isEqualTo(LocalDate.of(2026, 12, 1));
    }

    @Test
    void lastMonthIsTheWholePreviousMonth() {
        ReportRange range = ReportRange.parse("last_month", LocalDate.of(2027, 1, 10));
        assertThat(range.from()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(range.to()).isEqualTo(LocalDate.of(2026, 12, 31));
    }

    @Test
    void ytdAndYear() {
        ReportRange ytd = ReportRange.parse("ytd", TODAY);
        assertThat(ytd.from()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(ytd.to()).isEqualTo(TODAY);

        ReportRange last = ReportRange.parse("year:2025", TODAY);
        assertThat(last.from()).isEqualTo(LocalDate.of(2025, 1, 1));
        assertThat(last.to()).isEqualTo(LocalDate.of(2025, 12, 31));

        ReportRange current = ReportRange.parse("year:2026", TODAY);
        assertThat(current.from()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(current.to()).isEqualTo(TODAY);
    }

    @Test
    void customValidates() {
        ReportRange ok = ReportRange.parse("custom:2026-03-01..2026-03-05", TODAY);
        assertThat(ok.from()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(ok.to()).isEqualTo(LocalDate.of(2026, 3, 5));

        for (String bad :
                new String[] {
                    "custom:2026-03-05..2026-03-01",
                    "custom:2026-03-01..2026-12-14",
                    "custom:nonsense",
                    "bogus"
                }) {
            assertThatThrownBy(() -> ReportRange.parse(bad, TODAY))
                    .isInstanceOfSatisfying(
                            ApiException.class,
                            e -> {
                                assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                                assertThat(e.fieldErrors()).hasSize(1);
                                assertThat(e.fieldErrors().get(0).field()).isEqualTo("range");
                                assertThat(e.fieldErrors().get(0).message())
                                        .isEqualTo(
                                                "Pick a start date on or before the end date, and no"
                                                        + " later than today.");
                            });
        }
    }

    @Test
    void previousIsTheSameLengthBefore() {
        ReportRange previous =
                new ReportRange("custom", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31))
                        .previous();
        assertThat(previous.from()).isEqualTo(LocalDate.of(2026, 1, 29));
        assertThat(previous.to()).isEqualTo(LocalDate.of(2026, 2, 28));
    }

    @Test
    void wholeMonthsDetectsPartialRanges() {
        assertThat(ReportRange.parse("custom:2026-03-05..2026-04-30", TODAY).wholeMonths())
                .isFalse();
        assertThat(ReportRange.parse("custom:2026-03-01..2026-04-30", TODAY).wholeMonths())
                .isTrue();
        assertThat(ReportRange.parse("this_month", TODAY).wholeMonths()).isTrue();
        assertThat(ReportRange.parse("ytd", TODAY).wholeMonths()).isTrue();
        assertThat(ReportRange.parse("last_12_months", TODAY).wholeMonths()).isTrue();
    }
}
