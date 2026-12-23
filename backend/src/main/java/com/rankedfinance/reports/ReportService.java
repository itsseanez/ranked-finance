package com.rankedfinance.reports;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.categories.Category;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.categories.TransactionPage;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.networth.NetWorthRepository;
import com.rankedfinance.ranks.RankRepository;
import com.rankedfinance.reports.ReportTransactionsRepository.DrillDown;
import com.rankedfinance.reports.ReportTransactionsRepository.MerchantOption;
import com.rankedfinance.user.UserRepository;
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
 * the inputs.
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
    private final UserRepository users;
    private final Clock clock;

    public ReportService(
            ReportTotals totals,
            ReportTransactionsRepository transactions,
            NetWorthRepository netWorth,
            RankRepository ranks,
            CategoryRepository categories,
            AccountRepository accounts,
            UserRepository users,
            Clock clock) {
        this.totals = totals;
        this.transactions = transactions;
        this.netWorth = netWorth;
        this.ranks = ranks;
        this.categories = categories;
        this.accounts = accounts;
        this.users = users;
        this.clock = clock;
    }

    /** Today in the owner's time zone, never the server's. */
    LocalDate today(UUID userId) {
        return LocalDate.now(clock.withZone(users.timeZone(userId)));
    }

    /** Parses the {@code range} query value against the owner's today. */
    public ReportRange range(UUID userId, String value) {
        return ReportRange.parse(value, today(userId));
    }

    /**
     * Checks and builds a filter from query values. A group key expands to its categories. An id
     * that isn't one of the user's accounts, an unknown category or group, or a merchant none of
     * the user's transactions has is a {@code validation_failed} on that field.
     */
    public ReportFilter filter(
            UUID userId,
            List<String> accountIds,
            List<String> categoryKeys,
            List<String> merchantKeys) {
        Set<UUID> accountSet = new HashSet<>();
        if (accountIds != null && !accountIds.isEmpty()) {
            Set<UUID> owned =
                    accounts.findAll(householdOf(userId), userId).stream()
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
        return new ReportFilter(accountSet, categorySet, merchantSet);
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

    /** Every section of the report. Net worth ignores the filter. */
    public ReportResponse report(UUID userId, ReportRange range, ReportFilter filter) {
        return report(userId, range, filter, today(userId));
    }

    /**
     * The same, with the owner's today already known (the controller reads it once per request and
     * parses the range against it, so both use the same date even across midnight).
     */
    ReportResponse report(UUID userId, ReportRange range, ReportFilter filter, LocalDate today) {
        String currency = users.homeCurrency(userId);
        // Totals are the household's, over its shared accounts (Task 9 adds the "Just me" view).
        UUID householdId = householdOf(userId);
        Map<String, String> groupOfCategory = groupOfCategory();

        List<MonthCategoryTotal> current = totals.byMonthAndCategory(householdId, range, filter);
        CashFlow cashFlow =
                ReportMath.cashFlow(
                        current,
                        totals.investedByMonth(householdId, range, filter),
                        groupOfCategory);

        List<MonthCategoryTotal> previous =
                totals.byMonthAndCategory(householdId, range.previous(), filter);
        Optional<LocalDate> firstDate = totals.firstDate(householdId);
        Optional<ReportRange> window = averageWindow(firstDate, range.to(), today);
        List<MonthCategoryTotal> windowTotals =
                window.map(w -> totals.byMonthAndCategory(householdId, w, filter))
                        .orElse(List.of());
        int averageMonths = window.map(w -> w.months().size()).orElse(0);
        SpendingReport spending =
                ReportMath.spending(
                        current, previous, windowTotals, averageMonths, groupOfCategory);
        List<MerchantTotal> merchants =
                totals.topMerchants(householdId, range, filter, TOP_MERCHANTS);
        SpendingPace.Pace pace = pace(householdId, range, filter, current, previous, firstDate);

        IncomeSpending incomeSpending = ReportMath.incomeSpending(current, range.months());

        boolean monthEnds =
                ChronoUnit.DAYS.between(range.from(), range.to()) + 1 > DAILY_NET_WORTH_DAYS;
        NetWorthByType.NetWorthView worth =
                NetWorthByType.of(
                        netWorth.byTypeBetween(
                                householdOf(userId),
                                currency,
                                range.from(),
                                range.to(),
                                monthEnds));

        ReportRankLine.RankLineView rank =
                ReportRankLine.of(
                        ranks.state(householdOf(userId)).flatMap(RankRepository.State::rank),
                        ranks.historyBetween(householdOf(userId), range.from(), range.to()));

        return new ReportResponse(
                range.key(),
                range.from(),
                range.to(),
                today,
                currency,
                rank,
                ReportResponse.CashFlowView.of(cashFlow),
                ReportResponse.SpendingView.of(spending, averageMonths, merchants, pace),
                ReportResponse.IncomeSpendingView.of(incomeSpending),
                ReportResponse.NetWorthView.of(worth));
    }

    /**
     * The 12 complete months (months that ended before today) ending with the last complete month
     * on or before {@code to}, cut at the user's first transaction. A first month of history that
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
    public TransactionPage transactions(
            UUID userId,
            ReportRange range,
            ReportFilter filter,
            DrillDown target,
            String cursor,
            int limit) {
        if (target.groupKey() != null) {
            boolean isGroup =
                    categories.findAll().stream()
                            .anyMatch(
                                    c -> c.parentId() == null && c.key().equals(target.groupKey()));
            if (!isGroup) {
                throw unknown("groupKey", "Pick a category group.");
            }
        }
        return transactions.page(householdOf(userId), userId, range, filter, target, cursor, limit);
    }

    /** Merchants for the filter's search box. */
    public List<MerchantOption> merchants(UUID userId, String q) {
        return transactions.merchants(userId, q, ReportTransactionsRepository.MAX_MERCHANTS);
    }

    /**
     * The person's current household, the one their rows are written to (V35's fill trigger).
     * Temporary: this feature still works per person until its own household task.
     */
    private UUID householdOf(UUID userId) {
        return users.currentHouseholdId(userId).orElseThrow();
    }
}
