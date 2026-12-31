package com.rankedfinance.reports;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.reports.ReportTransactionsRepository.DrillDown;
import com.rankedfinance.reports.ReportTransactionsRepository.MerchantOption;
import com.rankedfinance.user.CurrentUser;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Reports page. Every endpoint takes the same {@code scope} ({@code household}, the default, or
 * {@code me}), {@code range}, {@code accountId}, {@code categoryKey} (a category or a group),
 * {@code merchantKey}, and {@code tagId} parameters; the list ones may repeat ({@code
 * accountId=a&accountId=b}). {@code untagged} keeps transactions with no tag, or with {@code tagId}
 * adds them to those with the tags.
 */
@RestController
@RequestMapping("/api/v1/reports")
class ReportController {

    private static final Pattern MONTH = Pattern.compile("\\d{4}-\\d{2}");
    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 100;
    private static final MediaType TEXT_CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ReportService service;

    ReportController(ReportService service) {
        this.service = service;
    }

    @GetMapping
    ReportResponse report(
            CurrentUser user,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String range,
            @RequestParam(required = false) List<String> accountId,
            @RequestParam(required = false) List<String> categoryKey,
            @RequestParam(required = false) List<String> merchantKey,
            @RequestParam(required = false) List<String> tagId,
            @RequestParam(required = false) Boolean untagged) {
        LocalDate today = service.today(user.householdId());
        ReportRange parsed = ReportRange.parse(range, today);
        ReportFilter filter =
                service.filter(user, scope, accountId, categoryKey, merchantKey, tagId, untagged);
        return service.report(user.householdId(), parsed, filter, today);
    }

    /**
     * One section as a CSV download: {@code cash-flow}, {@code spending}, {@code income}, {@code
     * income-spending} or {@code net-worth}. Spring matches {@code .csv} literally here (suffix
     * pattern matching is off), so {@code section} never includes it.
     */
    @GetMapping("/{section}.csv")
    ResponseEntity<String> csv(
            CurrentUser user,
            @PathVariable String section,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String range,
            @RequestParam(required = false) List<String> accountId,
            @RequestParam(required = false) List<String> categoryKey,
            @RequestParam(required = false) List<String> merchantKey,
            @RequestParam(required = false) List<String> tagId,
            @RequestParam(required = false) Boolean untagged) {
        if (!ReportCsv.SECTIONS.contains(section)) {
            throw new ApiException(ErrorCode.NOT_FOUND, "There's no report section by that name.");
        }
        LocalDate today = service.today(user.householdId());
        ReportRange parsed = ReportRange.parse(range, today);
        ReportFilter filter =
                service.filter(user, scope, accountId, categoryKey, merchantKey, tagId, untagged);
        ReportResponse report = service.report(user.householdId(), parsed, filter, today);
        String filename =
                "ranked-finance-" + section + "-" + parsed.from() + "-" + parsed.to() + ".csv";
        return csvFile(filename, ReportCsv.of(section, report, service.categoryNames()));
    }

    /** A CSV download by that name. */
    static ResponseEntity<String> csvFile(String filename, String body) {
        return ResponseEntity.ok()
                .contentType(TEXT_CSV)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename).build().toString())
                .body(body);
    }

    /**
     * The transactions behind a report number. The report's filter applies, and {@code groupKey},
     * {@code month} ({@code YYYY-MM}), {@code flow} ({@code income}, {@code spending}, {@code
     * income_spending}, {@code invested} or {@code cash_flow}) and {@code noMerchant} narrow it to
     * what was clicked. {@code limit} is 1..100, 50 by default.
     */
    @GetMapping("/transactions")
    ReportTransactionPage transactions(
            CurrentUser user,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String range,
            @RequestParam(required = false) List<String> accountId,
            @RequestParam(required = false) List<String> categoryKey,
            @RequestParam(required = false) List<String> merchantKey,
            @RequestParam(required = false) List<String> tagId,
            @RequestParam(required = false) Boolean untagged,
            @RequestParam(required = false) String groupKey,
            @RequestParam(required = false) String month,
            @RequestParam(required = false) String flow,
            @RequestParam(required = false) Boolean noMerchant,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        ReportRange parsed = service.range(user.householdId(), range);
        ReportFilter filter =
                service.filter(user, scope, accountId, categoryKey, merchantKey, tagId, untagged);
        DrillDown target =
                new DrillDown(
                        null,
                        blankToNull(groupKey),
                        null,
                        month(month),
                        blankToNull(flow),
                        Boolean.TRUE.equals(noMerchant));
        int size = Math.max(1, Math.min(limit == null ? DEFAULT_LIMIT : limit, MAX_LIMIT));
        return service.transactions(
                user.householdId(), user.id(), parsed, filter, target, cursor, size);
    }

    /**
     * Summary figures for the transactions matching the same filters as {@code /transactions}:
     * count, largest transaction, average absolute amount, income, spending, and invested.
     */
    @GetMapping("/transactions/summary")
    TransactionSummary transactionSummary(
            CurrentUser user,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String range,
            @RequestParam(required = false) List<String> accountId,
            @RequestParam(required = false) List<String> categoryKey,
            @RequestParam(required = false) List<String> merchantKey,
            @RequestParam(required = false) List<String> tagId,
            @RequestParam(required = false) Boolean untagged,
            @RequestParam(required = false) String groupKey,
            @RequestParam(required = false) String month,
            @RequestParam(required = false) String flow,
            @RequestParam(required = false) Boolean noMerchant) {
        ReportRange parsed = service.range(user.householdId(), range);
        ReportFilter filter =
                service.filter(user, scope, accountId, categoryKey, merchantKey, tagId, untagged);
        DrillDown target =
                new DrillDown(
                        null,
                        blankToNull(groupKey),
                        null,
                        month(month),
                        blankToNull(flow),
                        Boolean.TRUE.equals(noMerchant));
        return service.transactionSummary(user.householdId(), parsed, filter, target);
    }

    /**
     * One tag's page: this month, this year, and since its first transaction, the months between,
     * and what it went on. A 404 when the household has no such tag.
     */
    @GetMapping("/tags/{id}")
    TagReportResponse tagReport(
            CurrentUser user, @PathVariable UUID id, @RequestParam(required = false) String scope) {
        return service.tagReport(user, scope, id);
    }

    /** The tag page's months and breakdowns as one CSV table. */
    @GetMapping("/tags/{id}.csv")
    ResponseEntity<String> tagCsv(
            CurrentUser user, @PathVariable UUID id, @RequestParam(required = false) String scope) {
        TagReportResponse report = service.tagReport(user, scope, id);
        return csvFile(
                "ranked-finance-tag-" + report.today() + ".csv",
                ReportCsv.ofTag(report, service.categoryNames()));
    }

    /**
     * Merchants whose name contains {@code q}, for the merchant filter; blank lists the top. They
     * come from the rows the {@code scope} counts.
     */
    @GetMapping("/merchants")
    List<MerchantOption> merchants(
            CurrentUser user,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String q) {
        return service.merchants(user, scope, q);
    }

    private static YearMonth month(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        if (!MONTH.matcher(text).matches()) {
            throw badMonth();
        }
        try {
            return YearMonth.parse(text);
        } catch (DateTimeParseException e) {
            throw badMonth();
        }
    }

    private static ApiException badMonth() {
        return ApiException.invalidField("month", "Use a month like 2026-03.");
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
