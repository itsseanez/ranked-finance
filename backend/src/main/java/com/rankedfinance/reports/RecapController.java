package com.rankedfinance.reports;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.user.CurrentUser;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Monthly and yearly recaps. {@code scope} is {@code household} (the default) or {@code me}, as on
 * the Reports page; a guest may read the household's. Spring picks the {@code .csv} path over the
 * plain one for a name ending in it.
 */
@RestController
@RequestMapping("/api/v1/reports/recaps")
class RecapController {

    private final RecapService recaps;
    private final ReportService reports;

    RecapController(RecapService recaps, ReportService reports) {
        this.recaps = recaps;
        this.reports = reports;
    }

    /** The months and years that have a recap. */
    @GetMapping
    RecapsListResponse recaps(CurrentUser user, @RequestParam(required = false) String scope) {
        return recaps.list(user, scope);
    }

    /** One complete month, {@code YYYY-MM}. */
    @GetMapping("/monthly/{month}")
    MonthlyRecapResponse monthlyRecap(
            CurrentUser user,
            @PathVariable String month,
            @RequestParam(required = false) String scope) {
        return recaps.monthly(user, scope, month);
    }

    @GetMapping("/monthly/{month}.csv")
    ResponseEntity<String> monthlyRecapCsv(
            CurrentUser user,
            @PathVariable String month,
            @RequestParam(required = false) String scope) {
        MonthlyRecapResponse recap = recaps.monthly(user, scope, month);
        return ReportController.csvFile(
                "ranked-finance-monthly-recap-" + recap.month() + ".csv",
                ReportCsv.ofMonthlyRecap(recap, reports.categoryNames()));
    }

    /** One year; the current one runs to today and opens in February. */
    @GetMapping("/yearly/{year}")
    YearlyRecapResponse yearlyRecap(
            CurrentUser user,
            @PathVariable String year,
            @RequestParam(required = false) String scope) {
        return recaps.yearly(user, scope, year(year));
    }

    @GetMapping("/yearly/{year}.csv")
    ResponseEntity<String> yearlyRecapCsv(
            CurrentUser user,
            @PathVariable String year,
            @RequestParam(required = false) String scope) {
        YearlyRecapResponse recap = recaps.yearly(user, scope, year(year));
        return ReportController.csvFile(
                "ranked-finance-yearly-recap-" + recap.year() + ".csv",
                ReportCsv.ofYearlyRecap(recap, reports.categoryNames()));
    }

    private static int year(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw ApiException.invalidField("year", "Use a year like 2026.");
        }
    }
}
