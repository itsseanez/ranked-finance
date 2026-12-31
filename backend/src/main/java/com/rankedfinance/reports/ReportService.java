package com.rankedfinance.reports;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.categories.Category;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.categories.TagService;
import com.rankedfinance.categories.TagView;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.networth.NetWorthRepository;
import com.rankedfinance.ranks.RankRepository;
import com.rankedfinance.reports.ReportTransactionsRepository.DrillDown;
import com.rankedfinance.reports.ReportTransactionsRepository.MerchantOption;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.HouseholdRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Builds the Reports page: every section for one range and filter. {@link #report} is the one entry
 * point recaps and Ask will call too. Numbers come from {@link ReportMath}; this class only gathers
 * the inputs. Everything is the household's: the household view counts its shared accounts, and
 * Just me (a {@link ReportFilter} with an owner) the accounts the viewer owns.
 */
@Service
public class ReportService {

    /** How many merchants the Spending section lists. */
    static final int TOP_MERCHANTS = 10;

    /** The average spans at most this many complete months. */
    static final int AVERAGE_WINDOW = 12;

    /** Ranges longer than this read net worth at month-ends rather than every day. */
    static final long DAILY_NET_WORTH_DAYS = 366;

    private final ReportTotals totals;
    private final ReportTransactionsRepository transactions;
    private final NetWorthRepository netWorth;
    private final RankRepository ranks;
    private final CategoryRepository categories;
    private final AccountRepository accounts;
    private final HouseholdRepository households;
    private final TagService tags;
    private final Clock clock;

    public ReportService(
            ReportTotals totals,
            ReportTransactionsRepository transactions,
            NetWorthRepository netWorth,
            RankRepository ranks,
            CategoryRepository categories,
            AccountRepository accounts,
            HouseholdRepository households,
            TagService tags,
            Clock clock) {
        this.totals = totals;
        this.transactions = transactions;
        this.netWorth = netWorth;
        this.ranks = ranks;
        this.categories = categories;
        this.accounts = accounts;
        this.households = households;
        this.tags = tags;
        this.clock = clock;
    }

    /** Today in the household's time zone, never the server's. */
    LocalDate today(UUID householdId) {
        return LocalDate.now(clock.withZone(households.timeZone(householdId)));
    }

    /** Parses the {@code range} query value against the household's today. */
    public ReportRange range(UUID householdId, String value) {
        return ReportRange.parse(value, today(householdId));
    }

    /**
     * The person a {@code scope} query value counts the accounts of: null for {@code household}
     * (the default), the viewer for {@code me}. Anything else, or {@code me} from a guest (who owns
     * no accounts), is a {@code validation_failed} on {@code scope}.
     */
    public UUID ownerFor(CurrentUser viewer, String scope) {
        return viewer.ownerFor(scope);
    }

    /**
     * Checks and builds a filter from query values. A group key expands to its categories. An id
     * that isn't one of the accounts the viewer may pick (their visible accounts in the household
     * view, their own in Just me), an unknown category or group, or a tag the household doesn't
     * have is a {@code validation_failed} on that field; one message covers "no such account" and
     * "not yours", so neither leaks.
     */
    public ReportFilter filter(
            CurrentUser viewer,
            String scope,
            List<String> accountIds,
            List<String> categoryKeys,
            List<String> merchantKeys,
            List<String> tagIds,
            Boolean untagged) {
        UUID ownerId = ownerFor(viewer, scope);
        Set<UUID> accountSet = new HashSet<>();
        if (accountIds != null && !accountIds.isEmpty()) {
            Set<UUID> owned =
                    accounts.findAll(viewer.householdId(), viewer.id()).stream()
                            .filter(a -> ownerId == null || ownerId.equals(a.ownerUserId()))
                            .map(Account::id)
                            .collect(Collectors.toSet());
            for (String text : accountIds) {
                UUID id;
                try {
                    id = UUID.fromString(text.strip());
                } catch (IllegalArgumentException e) {
                    throw unknown("accountId", "Pick one of your accounts.");
                }
                if (!owned.contains(id)) {
                    throw unknown("accountId", "Pick one of your accounts.");
                }
                accountSet.add(id);
            }
        }

        Set<String> categorySet = new LinkedHashSet<>();
        if (categoryKeys != null && !categoryKeys.isEmpty()) {
            List<Category> all = categories.findAll();
            for (String key : categoryKeys) {
                Set<String> expanded = expand(all, key.strip());
                if (expanded.isEmpty()) {
                    throw unknown("categoryKey", "Pick a category or group.");
                }
                categorySet.addAll(expanded);
            }
        }

        // A merchant no transaction has is an empty match, not an error: a saved report keeps its
        // merchant filter after that merchant's transactions are gone.
        Set<String> merchantSet = new LinkedHashSet<>();
        if (merchantKeys != null) {
            merchantKeys.forEach(k -> merchantSet.add(k.strip()));
        }
        return new ReportFilter(
                accountSet,
                categorySet,
                merchantSet,
                ownerId,
                tags.requireIds(viewer.householdId(), "tagId", tagIds),
                Boolean.TRUE.equals(untagged));
    }

    /** A category's own key, a group's category keys, or nothing for an unknown key. */
    private static Set<String> expand(List<Category> all, String key) {
        Optional<Category> match = all.stream().filter(c -> c.key().equals(key)).findFirst();
        if (match.isEmpty()) {
            return Set.of();
        }
        Category c = match.get();
        if (c.parentId() != null) {
            return Set.of(c.key());
        }
        Set<String> children =
                all.stream()
                        .filter(child -> c.id().equals(child.parentId()))
                        .map(Category::key)
                        .collect(Collectors.toCollection(LinkedHashSet::new));
        return children.isEmpty() ? Set.of(c.key()) : children;
    }

    private static ApiException unknown(String field, String message) {
        return ApiException.invalidField(field, message);
    }

    /**
     * Every section of the report. Net worth ignores the account, category, merchant and tag
     * filters, but follows the view: shared accounts, or for Just me the viewer's own. The rank
     * line is always the household's.
     */
    public ReportResponse report(UUID householdId, ReportRange range, ReportFilter filter) {
        return report(householdId, range, filter, today(householdId));
    }

    /**
     * The same, with the household's today already known (the controller reads it once per request
     * and parses the range against it, so both use the same date even across midnight).
     */
    ReportResponse report(
            UUID householdId, ReportRange range, ReportFilter filter, LocalDate today) {
        String currency = households.homeCurrency(householdId);
        Map<String, String> groupOfCategory = groupOfCategory();

        List<MonthCategoryTotal> current = totals.byMonthAndCategory(householdId, range, filter);
        CashFlow cashFlow =
                ReportMath.cashFlow(
                        current,
                        totals.investedByMonth(householdId, range, filter),
                        groupOfCategory);

        ReportResponse.SpendingView spending =
                spending(householdId, range, filter, today, current, groupOfCategory);

        IncomeSpending incomeSpending =
                ReportMath.incomeSpending(
                        current,
                        range.months(),
                        IncomeSpendingBuckets.unitOf(range),
                        buckets(householdId, range, filter, current));

        IncomeReport income = income(householdId, range, filter, current);

        boolean monthEnds =
                ChronoUnit.DAYS.between(range.from(), range.to()) + 1 > DAILY_NET_WORTH_DAYS;
        NetWorthByType.NetWorthView worth =
                NetWorthByType.of(
                        netWorth.byTypeBetween(
                                householdId,
                                filter.ownerId(),
                                currency,
                                range.from(),
                                range.to(),
                                monthEnds));

        ReportRankLine.RankLineView rank =
                ReportRankLine.of(
                        ranks.state(householdId).flatMap(RankRepository.State::rank),
                        ranks.historyBetween(householdId, range.from(), range.to()));

        return new ReportResponse(
                range.key(),
                range.from(),
                range.to(),
                today,
                currency,
                rank,
                ReportResponse.CashFlowView.of(cashFlow),
                spending,
                ReportResponse.IncomeSpendingView.of(incomeSpending),
                ReportResponse.NetWorthView.of(worth),
                ReportResponse.IncomeView.of(income));
    }

    /**
     * Spending by category and merchant over the range, against the previous period and the monthly
     * average. {@code current} is the range's totals, already read.
     */
    private ReportResponse.SpendingView spending(
            UUID householdId,
            ReportRange range,
            ReportFilter filter,
            LocalDate today,
            List<MonthCategoryTotal> current,
            Map<String, String> groupOfCategory) {
        List<MonthCategoryTotal> previous =
                totals.byMonthAndCategory(householdId, range.previous(), filter);
        Optional<LocalDate> firstDate = totals.firstDate(householdId, filter);
        Optional<ReportRange> window = averageWindow(firstDate, range.to(), today);
        List<MonthCategoryTotal> windowTotals =
                window.map(w -> totals.byMonthAndCategory(householdId, w, filter))
                        .orElse(List.of());
        int averageMonths = window.map(w -> w.months().size()).orElse(0);
        SpendingReport report =
                ReportMath.spending(
                        current, previous, windowTotals, averageMonths, groupOfCategory);
        List<MerchantTotal> merchants =
                totals.topMerchants(householdId, range, filter, TOP_MERCHANTS);
        SpendingPace.Pace pace = pace(householdId, range, filter, current, previous, firstDate);
        return ReportResponse.SpendingView.of(report, averageMonths, merchants, pace);
    }

    /**
     * One tag's page: the report's own numbers, filtered to the tag, from its first counted
     * transaction to today. This month and this year are the ends of the same months, so the three
     * totals always agree. A 404 when the household has no such tag.
     */
    public TagReportResponse tagReport(CurrentUser viewer, String scope, UUID tagId) {
        UUID householdId = viewer.householdId();
        ReportFilter filter = ReportFilter.ofTag(tagId, ownerFor(viewer, scope));
        TagView tag = tags.get(householdId, viewer.id(), tagId);
        LocalDate today = today(householdId);
        String currency = households.homeCurrency(householdId);
        // Up to today, so a future-dated row doesn't count (as in every report range).
        Optional<ReportTotals.DateSpan> span =
                totals.countedSpan(
                        householdId, new ReportRange("all", ReportRange.EARLIEST, today), filter);
        if (span.isEmpty()) {
            return TagReportResponse.empty(tag, currency, today);
        }
        // A custom key: the running total and the buckets read what kind of range it is from it.
        LocalDate first = span.get().first();
        ReportRange range = new ReportRange("custom:" + first + ".." + today, first, today);
        List<MonthCategoryTotal> current = totals.byMonthAndCategory(householdId, range, filter);
        return TagReportResponse.of(
                tag,
                currency,
                today,
                span.get(),
                ReportMath.incomeSpending(
                        current, range.months(), IncomeSpendingBuckets.Unit.MONTH, List.of()),
                totals.countByMonth(householdId, range, filter),
                spending(householdId, range, filter, today, current, groupOfCategory()),
                ReportResponse.IncomeView.of(income(householdId, range, filter, current)));
    }

    /**
     * The 12 complete months (months that ended before today) ending with the last complete month
     * on or before {@code to}, cut at the view's first transaction. A first month of history that
     * starts after its 1st holds only part of a month's spending, so it is left out too. Empty when
     * no month qualifies.
     */
    private Optional<ReportRange> averageWindow(
            Optional<LocalDate> firstDate, LocalDate to, LocalDate today) {
        YearMonth last = YearMonth.from(to);
        if (!to.equals(last.atEndOfMonth())) {
            last = last.minusMonths(1);
        }
        if (!last.atEndOfMonth().isBefore(today)) {
            last = last.minusMonths(1);
        }
        YearMonth first = last.minusMonths(AVERAGE_WINDOW - 1);
        if (firstDate.isEmpty()) {
            return Optional.empty();
        }
        YearMonth firstFull = YearMonth.from(firstDate.get());
        if (firstDate.get().getDayOfMonth() != 1) {
            firstFull = firstFull.plusMonths(1);
        }
        if (firstFull.isAfter(last)) {
            return Optional.empty();
        }
        if (firstFull.isAfter(first)) {
            first = firstFull;
        }
        return Optional.of(new ReportRange("average", first.atDay(1), last.atEndOfMonth()));
    }

    /**
     * Spending's running total against the previous period's. A daily chart sums spending per day
     * over each period's indexed date range; a monthly one reuses the month totals already read for
     * the range (and for a custom range, the previous range's, which is the same days), reading
     * only the previous calendar year or 12 months when that differs, plus last year's same month
     * to today's day for a running year. With no transaction on or before the previous period's end
     * there is no previous line, and nothing is read for it.
     */
    private SpendingPace.Pace pace(
            UUID householdId,
            ReportRange range,
            ReportFilter filter,
            List<MonthCategoryTotal> current,
            List<MonthCategoryTotal> sameDaysBefore,
            Optional<LocalDate> firstDate) {
        ReportRange before = SpendingPace.previous(range);
        boolean hasHistory = firstDate.map(d -> !d.isAfter(before.to())).orElse(false);
        if (SpendingPace.granularity(range) == SpendingPace.Granularity.DAY) {
            return SpendingPace.daily(
                    range,
                    totals.spendingByDay(householdId, range, filter),
                    hasHistory ? totals.spendingByDay(householdId, before, filter) : null);
        }
        List<MonthCategoryTotal> previousMonths = null;
        if (hasHistory) {
            previousMonths =
                    before.equals(range.previous())
                            ? sameDaysBefore
                            : totals.byMonthAndCategory(householdId, before, filter);
        }
        // A running year compares with last year up to the same day: one more small read of last
        // year's same month, from its 1st to today's day of month.
        BigDecimal monthToDate =
                hasHistory
                        ? SpendingPace.previousMonthToDate(range)
                                .map(
                                        days ->
                                                totals
                                                        .spendingByDay(householdId, days, filter)
                                                        .values()
                                                        .stream()
                                                        .reduce(BigDecimal.ZERO, BigDecimal::add))
                                .orElse(null)
                        : null;
        return SpendingPace.monthly(
                range,
                SpendingPace.spendingByMonth(current),
                previousMonths == null ? null : SpendingPace.spendingByMonth(previousMonths),
                monthToDate);
    }

    /**
     * Income and spending split by the range's unit. Days and weeks read the range's days (92 at
     * most); months and years reuse the month totals already read.
     */
    private List<IncomeSpendingBuckets.Bucket> buckets(
            UUID householdId,
            ReportRange range,
            ReportFilter filter,
            List<MonthCategoryTotal> current) {
        return switch (IncomeSpendingBuckets.unitOf(range)) {
            case DAY, WEEK ->
                    IncomeSpendingBuckets.fromDays(
                            range, totals.flowByDay(householdId, range, filter));
            case MONTH, YEAR -> IncomeSpendingBuckets.fromMonths(range, current);
        };
    }

    /**
     * Income by category, by payer, and bucketed to match {@link IncomeSpendingBuckets}. Days and
     * weeks read per-day income rows; months and years reuse the category totals already read and
     * query monthly payer totals.
     */
    private IncomeReport income(
            UUID householdId,
            ReportRange range,
            ReportFilter filter,
            List<MonthCategoryTotal> current) {
        return switch (IncomeSpendingBuckets.unitOf(range)) {
            case DAY, WEEK ->
                    IncomeReport.fromDays(range, totals.incomeByDay(householdId, range, filter));
            case MONTH, YEAR ->
                    IncomeReport.fromMonths(
                            range,
                            current,
                            totals.incomeByPayerAndMonth(householdId, range, filter));
        };
    }

    /** Every category's and group's name by key, for the CSV's name columns. */
    Map<String, String> categoryNames() {
        Map<String, String> names = new HashMap<>();
        for (Category c : categories.findAll()) {
            names.put(c.key(), c.name());
        }
        return names;
    }

    /** Each category's group key; groups are the rows with no parent. */
    private Map<String, String> groupOfCategory() {
        List<Category> all = categories.findAll();
        Map<UUID, String> groupKeys = new HashMap<>();
        for (Category c : all) {
            if (c.parentId() == null) {
                groupKeys.put(c.id(), c.key());
            }
        }
        Map<String, String> out = new HashMap<>();
        for (Category c : all) {
            if (c.parentId() != null && groupKeys.containsKey(c.parentId())) {
                out.put(c.key(), groupKeys.get(c.parentId()));
            }
        }
        return out;
    }

    /** The transactions behind a report number, newest first. */
    public ReportTransactionPage transactions(
            UUID householdId,
            UUID viewerId,
            ReportRange range,
            ReportFilter filter,
            DrillDown target,
            String cursor,
            int limit) {
        validateGroup(target);
        return transactions.page(householdId, viewerId, range, filter, target, cursor, limit);
    }

    /** Aggregate figures for the transactions matching the list parameters. */
    public TransactionSummary transactionSummary(
            UUID householdId, ReportRange range, ReportFilter filter, DrillDown target) {
        validateGroup(target);
        return transactions.summary(householdId, range, filter, target);
    }

    private void validateGroup(DrillDown target) {
        if (target.groupKey() != null) {
            boolean isGroup =
                    categories.findAll().stream()
                            .anyMatch(
                                    c -> c.parentId() == null && c.key().equals(target.groupKey()));
            if (!isGroup) {
                throw unknown("groupKey", "Pick a category group.");
            }
        }
    }

    /** Merchants for the filter's search box, from the rows the view counts. */
    public List<MerchantOption> merchants(CurrentUser viewer, String scope, String q) {
        return transactions.merchants(
                viewer.householdId(),
                ownerFor(viewer, scope),
                q,
                ReportTransactionsRepository.MAX_MERCHANTS);
    }
}
