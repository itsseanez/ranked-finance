package com.rankedfinance.reports;

import java.time.LocalDate;
import java.util.List;

/**
 * Every recap there is, newest first: {@code months} ({@code YYYY-MM}) are complete calendar
 * months, {@code years} the years since the first data, the current one marked {@code yearToDate}.
 */
public record RecapsListResponse(LocalDate today, List<RecapYearItem> years, List<String> months) {

    public record RecapYearItem(int year, boolean yearToDate) {}

    static RecapsListResponse of(LocalDate today, RecapMath.Periods periods) {
        return new RecapsListResponse(
                today,
                periods.years().stream()
                        .map(y -> new RecapYearItem(y.year(), y.yearToDate()))
                        .toList(),
                periods.months().stream().map(Object::toString).toList());
    }
}
