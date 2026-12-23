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
    void aMonthIsTheWholeCalendarMonth() {
        ReportRange past = ReportRange.parse("month:2026-02", TODAY);
        assertThat(past.from()).isEqualTo(LocalDate.of(2026, 2, 1));
        assertThat(past.to()).isEqualTo(LocalDate.of(2026, 2, 28));

        ReportRange leap = ReportRange.parse("month:2024-02", TODAY);
        assertThat(leap.from()).isEqualTo(LocalDate.of(2024, 2, 1));
        assertThat(leap.to()).isEqualTo(LocalDate.of(2024, 2, 29));

        // The current month ends today, like this_month.
        ReportRange current = ReportRange.parse("month:2026-12", TODAY);
        assertThat(current.from()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(current.to()).isEqualTo(TODAY);
    }

    @Test
    void aQuarterIsTheWholeCalendarQuarter() {
        ReportRange q1 = ReportRange.parse("quarter:2026-Q1", TODAY);
        assertThat(q1.from()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(q1.to()).isEqualTo(LocalDate.of(2026, 3, 31));

        ReportRange q2 = ReportRange.parse("quarter:2026-Q2", TODAY);
        assertThat(q2.from()).isEqualTo(LocalDate.of(2026, 4, 1));
        assertThat(q2.to()).isEqualTo(LocalDate.of(2026, 6, 30));

        ReportRange q3 = ReportRange.parse("quarter:2025-Q3", TODAY);
        assertThat(q3.from()).isEqualTo(LocalDate.of(2025, 7, 1));
        assertThat(q3.to()).isEqualTo(LocalDate.of(2025, 9, 30));

        ReportRange current = ReportRange.parse("quarter:2026-Q4", TODAY);
        assertThat(current.from()).isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(current.to()).isEqualTo(TODAY);

        ReportRange thisQuarter = ReportRange.parse("this_quarter", TODAY);
        assertThat(thisQuarter.from()).isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(thisQuarter.to()).isEqualTo(TODAY);
    }

    @Test
    void futureEarlyAndMalformedPeriodsAreRejected() {
        for (String bad :
                new String[] {
                    "month:2027-01",
                    "month:1899-12",
                    "month:2026-13",
                    "month:2026-1",
                    "month:",
                    "quarter:2027-Q1",
                    "quarter:1899-Q4",
                    "quarter:2026-Q5",
                    "quarter:2026-Q0",
                    "quarter:2026-4",
                    "quarter:+1000000000-Q1"
                }) {
            assertThatThrownBy(() -> ReportRange.parse(bad, TODAY))
                    .as(bad)
                    .isInstanceOfSatisfying(
                            ApiException.class,
                            e -> assertThat(e.fieldErrors().get(0).field()).isEqualTo("range"));
        }
        assertThat(ReportRange.parse("month:1900-01", TODAY).from())
                .isEqualTo(LocalDate.of(1900, 1, 1));
        assertThat(ReportRange.parse("quarter:1900-Q1", TODAY).from())
                .isEqualTo(LocalDate.of(1900, 1, 1));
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
    void outOfRangeYearsAndEarlyDatesAreRejected() {
        for (String bad :
                new String[] {
                    "year:1000000000",
                    "year:-1000000000",
                    "year:1899",
                    "year:2027",
                    "custom:1899-12-31..2026-01-01",
                    "custom:+1000000000-01-01..2026-01-01"
                }) {
            assertThatThrownBy(() -> ReportRange.parse(bad, TODAY))
                    .as(bad)
                    .isInstanceOfSatisfying(
                            ApiException.class,
                            e -> {
                                assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                                assertThat(e.fieldErrors().get(0).field()).isEqualTo("range");
                            });
        }
        assertThat(ReportRange.parse("year:1900", TODAY).from())
                .isEqualTo(LocalDate.of(1900, 1, 1));
        assertThat(ReportRange.parse("custom:1900-01-01..1900-01-02", TODAY).from())
                .isEqualTo(LocalDate.of(1900, 1, 1));
    }

    @Test
    void aCustomRangeMayEndToday() {
        ReportRange range = ReportRange.parse("custom:2026-12-01..2026-12-13", TODAY);
        assertThat(range.to()).isEqualTo(TODAY);
    }

    @Test
    void previousCrossesAYearBoundary() {
        ReportRange previous = ReportRange.parse("custom:2026-01-01..2026-01-31", TODAY).previous();
        assertThat(previous.from()).isEqualTo(LocalDate.of(2025, 12, 1));
        assertThat(previous.to()).isEqualTo(LocalDate.of(2025, 12, 31));
    }

    @Test
    void previousCountsLeapDays() {
        // March 2024 is 31 days, so the previous 31 days end on Feb 29 (2024 is a leap year).
        ReportRange previous = ReportRange.parse("custom:2024-03-01..2024-03-31", TODAY).previous();
        assertThat(previous.from()).isEqualTo(LocalDate.of(2024, 1, 30));
        assertThat(previous.to()).isEqualTo(LocalDate.of(2024, 2, 29));
    }

    @Test
    void splitsIntoWholeMonthsAndEdgeDays() {
        ReportRange mid = ReportRange.parse("custom:2026-03-05..2026-06-10", TODAY);
        assertThat(mid.wholeMonthPart())
                .contains(new ReportRange(mid.key(), day(2026, 4, 1), day(2026, 5, 31)));
        assertThat(mid.edgeParts())
                .containsExactly(
                        new ReportRange(mid.key(), day(2026, 3, 5), day(2026, 3, 31)),
                        new ReportRange(mid.key(), day(2026, 6, 1), day(2026, 6, 10)));

        ReportRange whole = ReportRange.parse("last_12_months", TODAY);
        assertThat(whole.wholeMonthPart()).contains(whole);
        assertThat(whole.edgeParts()).isEmpty();

        // The current month ends today, so it is an edge.
        ReportRange ytd = ReportRange.parse("ytd", TODAY);
        assertThat(ytd.wholeMonthPart())
                .contains(new ReportRange("ytd", day(2026, 1, 1), day(2026, 11, 30)));
        assertThat(ytd.edgeParts())
                .containsExactly(new ReportRange("ytd", day(2026, 12, 1), TODAY));

        // Inside one month: no whole month, one edge.
        for (String value :
                new String[] {
                    "custom:2026-03-05..2026-03-20",
                    "custom:2026-03-01..2026-03-20",
                    "custom:2026-03-05..2026-03-31"
                }) {
            ReportRange r = ReportRange.parse(value, TODAY);
            assertThat(r.wholeMonthPart()).as(value).isEmpty();
            assertThat(r.edgeParts()).as(value).containsExactly(r);
        }

        // Two adjacent partial months, no whole month between.
        ReportRange two = ReportRange.parse("custom:2026-03-05..2026-04-10", TODAY);
        assertThat(two.wholeMonthPart()).isEmpty();
        assertThat(two.edgeParts())
                .containsExactly(
                        new ReportRange(two.key(), day(2026, 3, 5), day(2026, 3, 31)),
                        new ReportRange(two.key(), day(2026, 4, 1), day(2026, 4, 10)));
    }

    private static LocalDate day(int y, int m, int d) {
        return LocalDate.of(y, m, d);
    }
}
