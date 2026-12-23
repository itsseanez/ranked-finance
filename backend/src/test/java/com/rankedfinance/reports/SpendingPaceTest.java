package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.reports.SpendingPace.Granularity;
import com.rankedfinance.reports.SpendingPace.Pace;
import com.rankedfinance.reports.SpendingPace.Period;
import com.rankedfinance.reports.SpendingPace.Point;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class SpendingPaceTest {

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private static LocalDate day(int year, int month, int day) {
        return LocalDate.of(year, month, day);
    }

    /** One amount on every day of the range (or month of a monthly range). */
    private static Map<LocalDate, BigDecimal> everyDay(
            LocalDate from, LocalDate to, String amount) {
        Map<LocalDate, BigDecimal> out = new TreeMap<>();
        for (LocalDate x = from; !x.isAfter(to); x = x.plusDays(1)) {
            out.put(x, d(amount));
        }
        return out;
    }

    private static Point at(Pace pace, int position) {
        return pace.points().get(position - 1);
    }

    @Test
    void periodsComeFromTheRangeKey() {
        assertThat(SpendingPace.periodOf("this_month")).isEqualTo(Period.MONTH);
        assertThat(SpendingPace.periodOf("last_month")).isEqualTo(Period.MONTH);
        assertThat(SpendingPace.periodOf("month:2026-10")).isEqualTo(Period.MONTH);
        assertThat(SpendingPace.periodOf("this_quarter")).isEqualTo(Period.QUARTER);
        assertThat(SpendingPace.periodOf("quarter:2026-Q3")).isEqualTo(Period.QUARTER);
        assertThat(SpendingPace.periodOf("ytd")).isEqualTo(Period.YEAR);
        assertThat(SpendingPace.periodOf("year:2025")).isEqualTo(Period.YEAR);
        assertThat(SpendingPace.periodOf("last_12_months")).isEqualTo(Period.TWELVE_MONTHS);
        assertThat(SpendingPace.periodOf("custom:2026-01-01..2026-01-31")).isEqualTo(Period.CUSTOM);
    }

    @Test
    void thePreviousPeriodIsTheWholePreviousCalendarPeriod() {
        // A month cut at today still compares with the whole previous month.
        ReportRange dec = new ReportRange("this_month", day(2026, 12, 1), day(2026, 12, 12));
        assertThat(SpendingPace.previous(dec))
                .extracting(ReportRange::from, ReportRange::to)
                .containsExactly(day(2026, 11, 1), day(2026, 11, 30));

        ReportRange q4 = new ReportRange("this_quarter", day(2026, 10, 1), day(2026, 12, 12));
        assertThat(SpendingPace.previous(q4))
                .extracting(ReportRange::from, ReportRange::to)
                .containsExactly(day(2026, 7, 1), day(2026, 9, 30));

        ReportRange ytd = new ReportRange("ytd", day(2026, 1, 1), day(2026, 12, 12));
        assertThat(SpendingPace.previous(ytd))
                .extracting(ReportRange::from, ReportRange::to)
                .containsExactly(day(2025, 1, 1), day(2025, 12, 31));

        ReportRange twelve = new ReportRange("last_12_months", day(2027, 12, 1), day(2028, 11, 30));
        // Twelve calendar months, even across a leap day.
        assertThat(SpendingPace.previous(twelve))
                .extracting(ReportRange::from, ReportRange::to)
                .containsExactly(day(2026, 12, 1), day(2027, 11, 30));

        ReportRange custom =
                new ReportRange(
                        "custom:2026-11-01..2026-11-30", day(2026, 11, 1), day(2026, 11, 30));
        // Custom: the same number of days ending the day before.
        assertThat(SpendingPace.previous(custom))
                .extracting(ReportRange::from, ReportRange::to)
                .containsExactly(day(2026, 10, 2), day(2026, 10, 31));
    }

    @Test
    void granularityIsDailyForMonthsQuartersAndShortCustomRanges() {
        ReportRange q = new ReportRange("quarter:2026-Q3", day(2026, 7, 1), day(2026, 9, 30));
        ReportRange y = new ReportRange("year:2025", day(2025, 1, 1), day(2025, 12, 31));
        ReportRange days92 = new ReportRange("custom:x", day(2026, 1, 1), day(2026, 4, 2));
        ReportRange days93 = new ReportRange("custom:x", day(2026, 1, 1), day(2026, 4, 3));

        assertThat(SpendingPace.granularity(q)).isEqualTo(Granularity.DAY);
        assertThat(SpendingPace.granularity(y)).isEqualTo(Granularity.MONTH);
        assertThat(SpendingPace.granularity(days92)).isEqualTo(Granularity.DAY);
        assertThat(SpendingPace.granularity(days93)).isEqualTo(Granularity.MONTH);
        assertThat(
                        SpendingPace.granularity(
                                new ReportRange(
                                        "last_12_months", day(2025, 12, 1), day(2026, 11, 30))))
                .isEqualTo(Granularity.MONTH);
    }

    @Test
    void aThirtyOneDayMonthAgainstAThirtyDayMonthEndsAlone() {
        ReportRange dec = new ReportRange("month:2026-12", day(2026, 12, 1), day(2026, 12, 31));
        Map<LocalDate, BigDecimal> cur = everyDay(dec.from(), dec.to(), "10.00");
        Map<LocalDate, BigDecimal> prev = everyDay(day(2026, 11, 1), day(2026, 11, 30), "20.00");

        Pace pace = SpendingPace.daily(dec, cur, prev);

        assertThat(pace.granularity()).isEqualTo(Granularity.DAY);
        assertThat(pace.period()).isEqualTo(Period.MONTH);
        assertThat(pace.points()).hasSize(31);
        assertThat(at(pace, 1).date()).isEqualTo("2026-12-01");
        assertThat(at(pace, 1).previousDate()).isEqualTo("2026-11-01");
        assertThat(at(pace, 30).current()).isEqualByComparingTo("300.00");
        assertThat(at(pace, 30).previous()).isEqualByComparingTo("600.00");
        assertThat(at(pace, 31).current()).isEqualByComparingTo("310.00");
        assertThat(at(pace, 31).previous()).isNull();
        assertThat(at(pace, 31).previousDate()).isNull();
        // Day 31 has no November day: compare with November's whole month.
        assertThat(pace.currentToDate()).isEqualByComparingTo("310.00");
        assertThat(pace.previousAtSamePoint()).isEqualByComparingTo("600.00");
        assertThat(pace.difference()).isEqualByComparingTo("-290.00");
        assertThat(pace.through()).isEqualTo("2026-12-31");
        assertThat(pace.previousRange().from()).isEqualTo(day(2026, 11, 1));
    }

    @Test
    void aThirtyDayMonthAgainstAThirtyOneDayMonthShowsThePreviousExtraDayAlone() {
        ReportRange nov = new ReportRange("month:2026-11", day(2026, 11, 1), day(2026, 11, 30));
        Map<LocalDate, BigDecimal> prev = everyDay(day(2026, 10, 1), day(2026, 10, 31), "1.00");

        Pace pace = SpendingPace.daily(nov, Map.of(day(2026, 11, 2), d("50.00")), prev);

        assertThat(pace.points()).hasSize(31);
        assertThat(at(pace, 1).current()).isEqualByComparingTo("0.00");
        assertThat(at(pace, 2).current()).isEqualByComparingTo("50.00");
        assertThat(at(pace, 31).current()).isNull();
        assertThat(at(pace, 31).date()).isNull();
        assertThat(at(pace, 31).previousDate()).isEqualTo("2026-10-31");
        assertThat(at(pace, 31).previous()).isEqualByComparingTo("31.00");
        // By Nov 30, against Oct 30.
        assertThat(pace.previousAtSamePoint()).isEqualByComparingTo("30.00");
        assertThat(pace.difference()).isEqualByComparingTo("20.00");
    }

    @Test
    void februaryAgainstJanuaryAndMarchAgainstFebruary() {
        ReportRange feb = new ReportRange("month:2026-02", day(2026, 2, 1), day(2026, 2, 28));
        Pace febPace =
                SpendingPace.daily(
                        feb,
                        everyDay(feb.from(), feb.to(), "1.00"),
                        everyDay(day(2026, 1, 1), day(2026, 1, 31), "1.00"));
        assertThat(febPace.points()).hasSize(31);
        assertThat(at(febPace, 28).current()).isEqualByComparingTo("28.00");
        assertThat(at(febPace, 29).current()).isNull();
        assertThat(at(febPace, 29).previousDate()).isEqualTo("2026-01-29");

        ReportRange mar = new ReportRange("month:2026-03", day(2026, 3, 1), day(2026, 3, 31));
        Pace marPace =
                SpendingPace.daily(
                        mar,
                        everyDay(mar.from(), mar.to(), "1.00"),
                        everyDay(day(2026, 2, 1), day(2026, 2, 28), "2.00"));
        assertThat(marPace.points()).hasSize(31);
        assertThat(at(marPace, 29).previous()).isNull();
        assertThat(at(marPace, 29).current()).isEqualByComparingTo("29.00");
        assertThat(marPace.previousAtSamePoint()).isEqualByComparingTo("56.00");
    }

    @Test
    void todayMidMonthStopsTheCurrentLineAndThePreviousRunsItsFullLength() {
        ReportRange dec = new ReportRange("this_month", day(2026, 12, 1), day(2026, 12, 12));
        Map<LocalDate, BigDecimal> cur = everyDay(dec.from(), dec.to(), "100.00");
        Map<LocalDate, BigDecimal> prev = everyDay(day(2026, 11, 1), day(2026, 11, 30), "115.00");

        Pace pace = SpendingPace.daily(dec, cur, prev);

        assertThat(pace.points()).hasSize(31);
        // The axis runs to Dec 31 though neither line reaches it.
        assertThat(at(pace, 31).date()).isEqualTo("2026-12-31");
        assertThat(at(pace, 31).current()).isNull();
        assertThat(at(pace, 31).previous()).isNull();
        assertThat(at(pace, 12).current()).isEqualByComparingTo("1200.00");
        assertThat(at(pace, 13).current()).isNull();
        // The axis still names the current month's days after today.
        assertThat(at(pace, 13).date()).isEqualTo("2026-12-13");
        assertThat(at(pace, 30).previous()).isEqualByComparingTo("3450.00");
        assertThat(pace.through()).isEqualTo("2026-12-12");
        assertThat(pace.currentToDate()).isEqualByComparingTo("1200.00");
        assertThat(pace.previousAtSamePoint()).isEqualByComparingTo("1380.00");
        assertThat(pace.difference()).isEqualByComparingTo("-180.00");
    }

    @Test
    void quarterDaysLineUpByPositionInTheQuarter() {
        ReportRange q4 = new ReportRange("this_quarter", day(2026, 10, 1), day(2026, 12, 12));
        Pace pace =
                SpendingPace.daily(
                        q4,
                        Map.of(day(2026, 10, 15), d("40.00"), day(2026, 12, 12), d("2.50")),
                        Map.of(day(2026, 7, 15), d("30.00"), day(2026, 9, 30), d("1.00")));

        // Q3 has 92 days, Q4 has 92 too; Q4 is cut at Dec 12 (day 73).
        assertThat(pace.points()).hasSize(92);
        assertThat(at(pace, 15).date()).isEqualTo("2026-10-15");
        assertThat(at(pace, 15).previousDate()).isEqualTo("2026-07-15");
        assertThat(at(pace, 15).current()).isEqualByComparingTo("40.00");
        assertThat(at(pace, 15).previous()).isEqualByComparingTo("30.00");
        assertThat(at(pace, 73).current()).isEqualByComparingTo("42.50");
        assertThat(at(pace, 74).current()).isNull();
        assertThat(at(pace, 92).date()).isEqualTo("2026-12-31");
        assertThat(at(pace, 92).previous()).isEqualByComparingTo("31.00");
        assertThat(pace.previousAtSamePoint()).isEqualByComparingTo("30.00");
    }

    @Test
    void aYearIsMonthlyWithTheCurrentMonthPartial() {
        ReportRange ytd = new ReportRange("ytd", day(2026, 1, 1), day(2026, 12, 12));
        Map<YearMonth, BigDecimal> cur = new TreeMap<>();
        Map<YearMonth, BigDecimal> prev = new TreeMap<>();
        for (int m = 1; m <= 12; m++) {
            cur.put(YearMonth.of(2026, m), d("1000.00"));
            prev.put(YearMonth.of(2025, m), d("1100.00"));
        }
        cur.put(YearMonth.of(2026, 12), d("400.00")); // December so far

        Pace pace = SpendingPace.monthly(ytd, cur, prev);

        assertThat(pace.granularity()).isEqualTo(Granularity.MONTH);
        assertThat(pace.period()).isEqualTo(Period.YEAR);
        assertThat(pace.points()).hasSize(12);
        assertThat(at(pace, 1).date()).isEqualTo("2026-01");
        assertThat(at(pace, 1).previousDate()).isEqualTo("2025-01");
        assertThat(at(pace, 11).current()).isEqualByComparingTo("11000.00");
        assertThat(at(pace, 12).current()).isEqualByComparingTo("11400.00");
        assertThat(at(pace, 12).previous()).isEqualByComparingTo("13200.00");
        assertThat(pace.through()).isEqualTo("2026-12");
        assertThat(pace.difference()).isEqualByComparingTo("-1800.00");
    }

    @Test
    void aRunningYearComparesWithLastYearUpToTheSameDay() {
        ReportRange ytd = new ReportRange("ytd", day(2026, 1, 1), day(2026, 12, 22));
        assertThat(SpendingPace.previousMonthToDate(ytd))
                .get()
                .extracting(ReportRange::from, ReportRange::to)
                .containsExactly(day(2025, 12, 1), day(2025, 12, 22));
        Map<YearMonth, BigDecimal> cur = new TreeMap<>();
        Map<YearMonth, BigDecimal> prev = new TreeMap<>();
        for (int m = 1; m <= 12; m++) {
            cur.put(YearMonth.of(2026, m), d("100.00"));
            prev.put(YearMonth.of(2025, m), d("100.00"));
        }
        // Last December: 60.00 by the 22nd, then 900.00 after it, which must not count.
        prev.put(YearMonth.of(2025, 12), d("960.00"));

        Pace pace = SpendingPace.monthly(ytd, cur, prev, d("60.00"));

        assertThat(pace.currentToDate()).isEqualByComparingTo("1200.00");
        assertThat(pace.previousAtSamePoint()).isEqualByComparingTo("1160.00"); // 1100 + 60
        assertThat(pace.difference()).isEqualByComparingTo("40.00");
        // The line still shows last year's whole December.
        assertThat(at(pace, 12).previous()).isEqualByComparingTo("2060.00");
    }

    @Test
    void aRunningYearOnFebruary29thComparesWithFebruary28th() {
        ReportRange ytd = new ReportRange("ytd", day(2028, 1, 1), day(2028, 2, 29));
        // Feb 29 is the month's last day: the whole month counts, no partial read.
        assertThat(SpendingPace.previousMonthToDate(ytd)).isEmpty();
        ReportRange leapDayYear = new ReportRange("year:2025", day(2025, 1, 1), day(2025, 3, 10));
        assertThat(SpendingPace.previousMonthToDate(leapDayYear))
                .get()
                .extracting(ReportRange::from, ReportRange::to)
                .containsExactly(day(2024, 3, 1), day(2024, 3, 10));
        ReportRange afterLeap = new ReportRange("ytd", day(2029, 1, 1), day(2029, 1, 31));
        assertThat(SpendingPace.previousMonthToDate(afterLeap)).isEmpty();
    }

    @Test
    void onlyARunningYearReadsAPartialMonth() {
        assertThat(
                        SpendingPace.previousMonthToDate(
                                new ReportRange("year:2025", day(2025, 1, 1), day(2025, 12, 31))))
                .isEmpty();
        assertThat(
                        SpendingPace.previousMonthToDate(
                                new ReportRange(
                                        "last_12_months", day(2025, 12, 1), day(2026, 11, 30))))
                .isEmpty();
        // A custom range compares whole windows of the same length, even one ending today.
        assertThat(
                        SpendingPace.previousMonthToDate(
                                new ReportRange("custom:x", day(2026, 1, 15), day(2026, 12, 22))))
                .isEmpty();
    }

    @Test
    void aYearInJanuaryStillShowsLastYearsTwelveMonths() {
        ReportRange ytd = new ReportRange("ytd", day(2027, 1, 1), day(2027, 1, 5));
        Pace pace =
                SpendingPace.monthly(
                        ytd,
                        Map.of(YearMonth.of(2027, 1), d("50.00")),
                        Map.of(YearMonth.of(2026, 1), d("70.00")));

        assertThat(pace.points()).hasSize(12);
        assertThat(at(pace, 2).current()).isNull();
        assertThat(at(pace, 2).date()).isEqualTo("2027-02");
        assertThat(at(pace, 12).previous()).isEqualByComparingTo("70.00");
        assertThat(pace.previousAtSamePoint()).isEqualByComparingTo("70.00");
    }

    @Test
    void aShortCustomRangeIsDailyAgainstTheSameNumberOfDaysBefore() {
        ReportRange custom =
                new ReportRange(
                        "custom:2026-11-01..2026-11-30", day(2026, 11, 1), day(2026, 11, 30));
        Pace pace =
                SpendingPace.daily(
                        custom,
                        Map.of(day(2026, 11, 30), d("5.00")),
                        Map.of(day(2026, 10, 2), d("7.00"), day(2026, 10, 1), d("999.00")));

        assertThat(pace.period()).isEqualTo(Period.CUSTOM);
        assertThat(pace.points()).hasSize(30);
        assertThat(at(pace, 1).previousDate()).isEqualTo("2026-10-02");
        // Oct 1 is outside the previous 30 days, so it never counts.
        assertThat(at(pace, 30).previous()).isEqualByComparingTo("7.00");
        assertThat(pace.previousDays()).isEqualTo(30);
    }

    @Test
    void aLongCustomRangeIsMonthlyByTheCalendarMonthsEachRangeTouches() {
        ReportRange custom =
                new ReportRange("custom:x", day(2026, 1, 15), day(2026, 6, 20)); // 157 days
        ReportRange previous = SpendingPace.previous(custom);
        assertThat(previous.from()).isEqualTo(day(2025, 8, 11));
        assertThat(previous.to()).isEqualTo(day(2026, 1, 14));

        Pace pace =
                SpendingPace.monthly(
                        custom,
                        Map.of(YearMonth.of(2026, 1), d("10.00"), YearMonth.of(2026, 6), d("5.00")),
                        Map.of(YearMonth.of(2025, 8), d("3.00"), YearMonth.of(2026, 1), d("4.00")));

        assertThat(pace.granularity()).isEqualTo(Granularity.MONTH);
        // Jan..Jun is six months; Aug 2025..Jan 2026 is six too.
        assertThat(pace.points()).hasSize(6);
        assertThat(at(pace, 1).date()).isEqualTo("2026-01");
        assertThat(at(pace, 1).previousDate()).isEqualTo("2025-08");
        assertThat(at(pace, 6).current()).isEqualByComparingTo("15.00");
        assertThat(at(pace, 6).previous()).isEqualByComparingTo("7.00");
    }

    @Test
    void aLongCustomRangeComparesWithTheWholePreviousWindowEvenWhenItTouchesMoreMonths() {
        // 153 days: March..July is five months, but the 153 days before (Sep 29..Feb 28) touch six.
        ReportRange custom = new ReportRange("custom:x", day(2026, 3, 1), day(2026, 7, 31));
        assertThat(SpendingPace.previous(custom))
                .extracting(ReportRange::from, ReportRange::to)
                .containsExactly(day(2025, 9, 29), day(2026, 2, 28));
        Map<YearMonth, BigDecimal> cur = new TreeMap<>();
        for (int m = 3; m <= 7; m++) {
            cur.put(YearMonth.of(2026, m), d("100.00"));
        }
        Map<YearMonth, BigDecimal> prev = new TreeMap<>();
        prev.put(YearMonth.of(2025, 9), d("5.00")); // Sep 29..30
        for (int m = 10; m <= 12; m++) {
            prev.put(YearMonth.of(2025, m), d("100.00"));
        }
        prev.put(YearMonth.of(2026, 1), d("100.00"));
        prev.put(YearMonth.of(2026, 2), d("100.00"));

        Pace pace = SpendingPace.monthly(custom, cur, prev);

        assertThat(pace.points()).hasSize(6);
        assertThat(at(pace, 6).previous()).isEqualByComparingTo("505.00");
        // The same number of days on both sides: the whole previous window, February included.
        assertThat(pace.currentToDate()).isEqualByComparingTo("500.00");
        assertThat(pace.previousAtSamePoint()).isEqualByComparingTo("505.00");
        assertThat(pace.difference()).isEqualByComparingTo("-5.00");
    }

    @Test
    void refundsCanMakeTheRunningTotalDip() {
        ReportRange nov = new ReportRange("month:2026-11", day(2026, 11, 1), day(2026, 11, 3));
        Pace pace =
                SpendingPace.daily(
                        nov,
                        Map.of(
                                day(2026, 11, 1), d("100.00"),
                                day(2026, 11, 2), d("-140.00"), // a refund larger than spending
                                day(2026, 11, 3), d("0.10")),
                        Map.of());

        assertThat(at(pace, 1).current()).isEqualByComparingTo("100.00");
        assertThat(at(pace, 2).current()).isEqualByComparingTo("-40.00");
        assertThat(at(pace, 3).current()).isEqualByComparingTo("-39.90");
    }

    @Test
    void emptyPeriodsAreZeroNotMissing() {
        ReportRange nov = new ReportRange("month:2026-11", day(2026, 11, 1), day(2026, 11, 30));

        Pace pace = SpendingPace.daily(nov, Map.of(), Map.of());

        assertThat(pace.points()).hasSize(31);
        assertThat(at(pace, 30).current()).isEqualByComparingTo("0.00");
        assertThat(at(pace, 31).previous()).isEqualByComparingTo("0.00");
        assertThat(pace.currentToDate()).isEqualByComparingTo("0.00");
        assertThat(pace.previousAtSamePoint()).isEqualByComparingTo("0.00");
        assertThat(pace.difference()).isEqualByComparingTo("0.00");
        assertThat(pace.difference().scale()).isEqualTo(2); // cents, ready to send
    }

    @Test
    void withNoHistoryBeforeThePeriodThereIsNoPreviousLine() {
        ReportRange dec = new ReportRange("this_month", day(2026, 12, 1), day(2026, 12, 12));

        Pace pace = SpendingPace.daily(dec, Map.of(day(2026, 12, 3), d("9.00")), null);

        // The axis still runs to the end of December.
        assertThat(pace.points()).hasSize(31);
        assertThat(at(pace, 12).current()).isEqualByComparingTo("9.00");
        assertThat(at(pace, 13).current()).isNull();
        assertThat(at(pace, 31).date()).isEqualTo("2026-12-31");
        assertThat(pace.points()).allSatisfy(p -> assertThat(p.previous()).isNull());
        assertThat(pace.points()).allSatisfy(p -> assertThat(p.previousDate()).isNull());
        assertThat(pace.currentToDate()).isEqualByComparingTo("9.00");
        assertThat(pace.previousAtSamePoint()).isNull();
        assertThat(pace.difference()).isNull();
    }

    @Test
    void monthlySpendingAddsSpendingCategoriesOnly() {
        YearMonth nov = YearMonth.of(2026, 11);
        Map<YearMonth, BigDecimal> byMonth =
                SpendingPace.spendingByMonth(
                        List.of(
                                new MonthCategoryTotal(
                                        nov, "food.groceries", CategoryKind.SPENDING, d("-40.00")),
                                new MonthCategoryTotal(
                                        nov,
                                        "shopping.clothing",
                                        CategoryKind.SPENDING,
                                        d("15.00")),
                                new MonthCategoryTotal(
                                        nov, "income.paycheck", CategoryKind.INCOME, d("900.00"))));

        assertThat(byMonth).containsOnlyKeys(nov);
        assertThat(byMonth.get(nov)).isEqualByComparingTo("25.00");
    }
}
