package com.rankedfinance.reports;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.networth.NetWorthRepository;
import com.rankedfinance.ranks.LegendProgress;
import com.rankedfinance.ranks.LegendProgressService;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankRepository;
import com.rankedfinance.reports.RecapViews.RecapNetWorthView;
import com.rankedfinance.reports.RecapViews.RecapSummaryView;
import com.rankedfinance.reports.RecapViews.RecapTag;
import com.rankedfinance.reports.ReportRankLine.RankLineView;
import com.rankedfinance.reports.YearlyRecapResponse.RecapLegendView;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.HouseholdRepository;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;

/**
 * The monthly and yearly recaps, worked out when one is opened and never stored, so a late
 * transaction or a changed category shows the next time. It reads through the same queries and math
 * as {@link ReportService}: a recap's numbers are the report's for the same days and view. The rank
 * and the progress toward Legend are always the household's, in Just me too.
 */
@Service
public class RecapService {

    /** How many of the biggest purchases a monthly recap lists. */
    static final int LARGEST_TRANSACTIONS = 10;

    private static final Pattern MONTH = Pattern.compile("\\d{4}-\\d{2}");

    private final ReportService reports;
    private final ReportTotals totals;
    private final ReportTransactionsRepository transactions;
    private final NetWorthRepository netWorth;
    private final RankRepository ranks;
    private final LegendProgressService legend;
    private final HouseholdRepository households;

    public RecapService(
            ReportService reports,
            ReportTotals totals,
            ReportTransactionsRepository transactions,
            NetWorthRepository netWorth,
            RankRepository ranks,
            LegendProgressService legend,
            HouseholdRepository households) {
        this.reports = reports;
        this.totals = totals;
        this.transactions = transactions;
        this.netWorth = netWorth;
        this.ranks = ranks;
        this.legend = legend;
        this.households = households;
    }

    /** What every recap of one request reads: whose money, and how far back the data goes. */
    private record View(
            UUID householdId,
            ReportFilter filter,
            LocalDate today,
            String currency,
            Optional<LocalDate> firstTransaction,
            Optional<LocalDate> earliest) {

        /** Whether any transaction is old enough for a period ending on {@code to}. */
        boolean hasTransactionsBy(LocalDate to) {
            return firstTransaction.isPresent() && !firstTransaction.get().isAfter(to);
        }
    }

    private View view(CurrentUser viewer, String scope) {
        UUID householdId = viewer.householdId();
        UUID ownerId = viewer.ownerFor(scope);
        ReportFilter filter = new ReportFilter(null, null, null, ownerId);
        String currency = households.homeCurrency(householdId);
        Optional<LocalDate> firstTransaction = totals.firstDate(householdId, filter);
        Optional<LocalDate> firstBalance = netWorth.earliestDate(householdId, ownerId, currency);
        return new View(
                householdId,
                filter,
                reports.today(householdId),
                currency,
                firstTransaction,
                Stream.of(firstTransaction, firstBalance)
                        .flatMap(Optional::stream)
                        .min(LocalDate::compareTo));
    }

    /** Every recap the view has, from its first transaction or balance. */
    public RecapsListResponse list(CurrentUser viewer, String scope) {
        View view = view(viewer, scope);
        return RecapsListResponse.of(
                view.today(), RecapMath.periods(view.earliest(), view.today()));
    }

    /** One complete month ({@code YYYY-MM}); any other month is a 400 on {@code month}. */
    public MonthlyRecapResponse monthly(CurrentUser viewer, String scope, String monthText) {
        View view = view(viewer, scope);
        UUID householdId = view.householdId();
        LocalDate today = view.today();
        YearMonth month = month(monthText, today);
        ReportRange range = new ReportRange("month:" + month, month.atDay(1), month.atEndOfMonth());
        YearMonth before = month.minusMonths(1);
        Map<String, String> groupOfCategory = reports.groupOfCategory();

        List<MonthCategoryTotal> current =
                totals.byMonthAndCategory(householdId, range, view.filter());
        List<MonthCategoryTotal> previous =
                view.hasTransactionsBy(before.atEndOfMonth())
                        ? totals.byMonthAndCategory(
                                householdId,
                                new ReportRange(
                                        "month:" + before, before.atDay(1), before.atEndOfMonth()),
                                view.filter())
                        : null;
        // The Reports page's own window, so its averages and these are the same numbers.
        Optional<ReportRange> window =
                ReportService.averageWindow(view.firstTransaction(), range.to(), today);
        List<MonthCategoryTotal> windowTotals =
                window.map(w -> totals.byMonthAndCategory(householdId, w, view.filter()))
                        .orElse(List.of());
        int averageMonths = window.map(w -> w.months().size()).orElse(0);

        return new MonthlyRecapResponse(
                month.toString(),
                range.from(),
                range.to(),
                today,
                view.currency(),
                view.earliest().filter(d -> !YearMonth.from(d).isAfter(before)).isPresent()
                        ? before.toString()
                        : null,
                RecapMath.isComplete(month.plusMonths(1), today)
                        ? month.plusMonths(1).toString()
                        : null,
                rank(householdId, range),
                RecapSummaryView.of(
                        RecapMath.summary(
                                cashFlow(view, range, current, groupOfCategory),
                                previous,
                                windowTotals,
                                averageMonths)),
                netWorth(view, range),
                averageMonths,
                RecapMath.topCategories(
                                current, previous, windowTotals, averageMonths, groupOfCategory)
                        .stream()
                        .map(MonthlyRecapResponse.RecapCategoryLine::of)
                        .toList(),
                RecapMath.biggestChanges(current, windowTotals, averageMonths, groupOfCategory)
                        .stream()
                        .map(MonthlyRecapResponse.RecapCategoryChange::of)
                        .toList(),
                transactions.largestSpending(
                        householdId, viewer.id(), range, view.filter(), LARGEST_TRANSACTIONS),
                RecapTag.of(totals.tagTotals(householdId, range, view.filter())));
    }

    /**
     * One calendar year, or the current one up to today from February on; any other year is a 400
     * on {@code year}.
     */
    public YearlyRecapResponse yearly(CurrentUser viewer, String scope, int year) {
        View view = view(viewer, scope);
        UUID householdId = view.householdId();
        LocalDate today = view.today();
        if (year < ReportRange.EARLIEST.getYear() || !RecapMath.hasYearRecap(year, today)) {
            throw ApiException.invalidField("year", "Pick a past year, or this one from February.");
        }
        boolean yearToDate = year == today.getYear();
        ReportRange range =
                new ReportRange(
                        "year:" + year,
                        LocalDate.of(year, 1, 1),
                        yearToDate ? today : LocalDate.of(year, 12, 31));
        // The same days a year earlier; minusYears turns February 29 into the 28th.
        ReportRange before =
                new ReportRange(
                        "year:" + (year - 1), range.from().minusYears(1), range.to().minusYears(1));
        boolean hasPrevious = view.hasTransactionsBy(before.to());
        Map<String, String> groupOfCategory = reports.groupOfCategory();

        List<MonthCategoryTotal> current =
                totals.byMonthAndCategory(householdId, range, view.filter());
        List<MonthCategoryTotal> previous =
                hasPrevious ? totals.byMonthAndCategory(householdId, before, view.filter()) : null;
        List<IncomeSpending.Month> months =
                ReportMath.incomeSpending(
                                current,
                                range.months(),
                                IncomeSpendingBuckets.Unit.MONTH,
                                List.of())
                        .months();
        RecapMath.BestAndWorst picked = RecapMath.bestAndWorst(months, today);
        List<LegendProgress> progress =
                legend.legendProgress(householdId, List.of(range.from(), range.to()));

        return new YearlyRecapResponse(
                year,
                yearToDate,
                range.from(),
                range.to(),
                today,
                view.currency(),
                hasPrevious ? before.from() : null,
                hasPrevious ? before.to() : null,
                view.earliest().filter(d -> d.getYear() < year).isPresent() ? year - 1 : null,
                RecapMath.hasYearRecap(year + 1, today) ? year + 1 : null,
                ranks.rankOn(householdId, range.from()).map(Rank::key).orElse(null),
                rank(householdId, range),
                RecapSummaryView.of(
                        RecapMath.summary(
                                cashFlow(view, range, current, groupOfCategory),
                                previous,
                                List.of(),
                                0)),
                netWorth(view, range),
                RecapLegendView.of(progress.get(0), progress.get(1)),
                RecapMath.groups(current, previous, groupOfCategory).stream()
                        .map(YearlyRecapResponse.RecapGroupLine::of)
                        .toList(),
                months.stream().map(m -> month(m, view)).toList(),
                picked.best() == null ? null : picked.best().month().toString(),
                picked.worst() == null ? null : picked.worst().month().toString(),
                RecapTag.of(totals.tagTotals(householdId, range, view.filter())));
    }

    private static YearlyRecapResponse.RecapMonth month(IncomeSpending.Month m, View view) {
        boolean complete = RecapMath.isComplete(m.month(), view.today());
        return new YearlyRecapResponse.RecapMonth(
                m.month().toString(),
                ReportResponse.money(m.income()),
                ReportResponse.money(m.spending()),
                ReportResponse.money(m.saved()),
                m.savingsRate(),
                complete,
                complete
                        && view.earliest()
                                .filter(d -> !YearMonth.from(d).isAfter(m.month()))
                                .isPresent());
    }

    /** The report's own cash flow, for its income, spending, saved, invested, and rate. */
    private CashFlow cashFlow(
            View view,
            ReportRange range,
            List<MonthCategoryTotal> current,
            Map<String, String> groupOfCategory) {
        return ReportMath.cashFlow(
                current,
                totals.investedByMonth(view.householdId(), range, view.filter()),
                groupOfCategory);
    }

    private RecapNetWorthView netWorth(View view, ReportRange range) {
        return RecapNetWorthView.of(
                RecapMath.netWorth(
                        NetWorthByType.of(
                                netWorth.byTypeBetween(
                                        view.householdId(),
                                        view.filter().ownerId(),
                                        view.currency(),
                                        range.from(),
                                        range.to(),
                                        false))));
    }

    /** The rank held at the range's end, not today's, and the changes inside it. */
    private RankLineView rank(UUID householdId, ReportRange range) {
        return ReportRankLine.of(
                ranks.rankOn(householdId, range.to()),
                ranks.historyBetween(householdId, range.from(), range.to()));
    }

    private static YearMonth month(String text, LocalDate today) {
        YearMonth month = null;
        if (MONTH.matcher(text).matches()) {
            try {
                month = YearMonth.parse(text);
            } catch (DateTimeException e) {
                // A month like 2026-13; refused below.
            }
        }
        if (month == null
                || month.atDay(1).isBefore(ReportRange.EARLIEST)
                || !RecapMath.isComplete(month, today)) {
            throw ApiException.invalidField("month", "Pick a month that is over, like 2026-03.");
        }
        return month;
    }
}
