package com.rankedfinance.ranks;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NetWorthCounting;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import com.rankedfinance.ranks.RankFacts.Debt;
import com.rankedfinance.ranks.RankFacts.FactAccount;
import com.rankedfinance.ranks.RankFacts.HabitWindow;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Gathers one day's real numbers for the rank rules. It only reads, and it decides nothing: {@link
 * RankEvaluator} turns the facts into a rank.
 *
 * <p>An account's balance comes from that day's snapshot row, while its settings (APR, debt type,
 * the pays-in-full switch, the emergency fund mark, statement fields) are the current ones: the app
 * keeps no history of those.
 */
@Service
public class RankFactsService {

    /**
     * A linked account that hasn't synced for this long is stale. This is a data-freshness rule,
     * not a rank rule, so it is a constant here and not a row in {@code rank_definitions}; see
     * "Rank timing policies" in docs/design.md.
     */
    static final Duration STALE_AFTER = Duration.ofDays(7);

    /**
     * Everything a run of days reads, loaded once so a replay over years asks the database a fixed
     * number of times, not once per day: the accounts (and whether the residence is answered), the
     * rules, the monthly totals every day in the range can need, each day's balances (reaching back
     * one averaging window of Diamond to Legend before the first day), each day's income and money
     * invested (reaching back one Platinum window), and which linked accounts are stale today.
     * {@code investedAssetsByDay} is a cache filled lazily, so each day's total is added up once
     * however many windows read it.
     */
    record Context(
            UUID userId,
            LocalDate today,
            String homeCurrency,
            List<Account> accounts,
            boolean residenceAnswered,
            RankRules rules,
            Optional<LocalDate> earliestTransaction,
            Map<YearMonth, List<MonthTotal>> monthlyTotals,
            Map<LocalDate, Map<UUID, BigDecimal>> balancesByDay,
            NavigableMap<LocalDate, BigDecimal> incomeByDay,
            NavigableMap<LocalDate, BigDecimal> investedByDay,
            BigDecimal monthlyContributions,
            Set<UUID> staleToday,
            Map<LocalDate, Optional<BigDecimal>> investedAssetsByDay) {}

    private final RankFactsRepository repository;
    private final RankDefinitions definitions;
    private final AccountRepository accounts;
    private final MonthlyTotalsRepository monthlyTotals;
    private final UserRepository users;
    private final Clock clock;

    public RankFactsService(
            RankFactsRepository repository,
            RankDefinitions definitions,
            AccountRepository accounts,
            MonthlyTotalsRepository monthlyTotals,
            UserRepository users,
            Clock clock) {
        this.repository = repository;
        this.definitions = definitions;
        this.accounts = accounts;
        this.monthlyTotals = monthlyTotals;
        this.users = users;
        this.clock = clock;
    }

    public RankFacts factsFor(UUID userId, LocalDate date) {
        // "Today" is the owner's date, not the server's.
        LocalDate today = LocalDate.now(clock.withZone(users.timeZone(userId)));
        return factsFor(context(userId, today, date, date), date);
    }

    /**
     * Loads what every day from {@code from} through {@code to} shares. The caller passes the
     * owner's {@code today}, so one run reads the clock once and can't straddle midnight.
     */
    Context context(UUID userId, LocalDate today, LocalDate from, LocalDate to) {
        RankRules rules = definitions.rules();
        // The oldest day reads as many months before it as the average does; the newest reads up
        // to last month.
        YearMonth firstMonth = YearMonth.from(from).minusMonths(rules.averageMonths());
        YearMonth lastMonth = YearMonth.from(to).minusMonths(1);
        // The oldest day's income window starts this far back.
        LocalDate firstWindowDay = investingStart(from, rules);
        // So does the average of daily balances that Diamond to Legend share.
        LocalDate firstBalanceDay = from;
        OptionalInt window = rules.sharedWindowDays();
        if (window.isPresent()) {
            firstBalanceDay = from.minusDays(window.getAsInt() - 1L);
        }
        List<Account> all = accounts.findAll(userId);
        return new Context(
                userId,
                today,
                users.homeCurrency(userId),
                all,
                // From the user's answer and every account, not one day's counted list: a sold
                // residence, or a day before its first row, still leaves the rentals counting.
                LegendAssets.residenceAnswered(users.ownsNoHome(userId), all),
                rules,
                repository.earliestTransaction(userId),
                monthlyTotals.forMonths(userId, firstMonth, lastMonth),
                repository.balancesByDay(userId, firstBalanceDay, to),
                repository.incomeByDay(userId, firstWindowDay, to),
                repository.investedByDay(userId, firstWindowDay, to),
                repository.monthlyContributions(userId),
                repository.staleAccountIds(userId, clock.instant().minus(STALE_AFTER)),
                new HashMap<>());
    }

    /**
     * One day's counted accounts and their balances. A past day keeps only accounts with a row that
     * day; today keeps every counted account, with the latest balance standing in for a row not
     * written yet, so {@code balances} leaves out only a new account with no balance at all.
     */
    record CountedDay(List<Account> accounts, Map<UUID, BigDecimal> balances) {}

    private static CountedDay countedOn(Context context, LocalDate date) {
        return countedOn(
                context.accounts(),
                context.homeCurrency(),
                context.balancesByDay().getOrDefault(date, Map.of()),
                date,
                date.equals(context.today()));
    }

    /**
     * The same, from the user's accounts and that day's snapshot rows ({@code onTheDay}); {@code
     * isToday} lets the latest balance stand in for a row not written yet. Pure.
     */
    static CountedDay countedOn(
            List<Account> accounts,
            String homeCurrency,
            Map<UUID, BigDecimal> onTheDay,
            LocalDate date,
            boolean isToday) {
        List<Account> counted = new ArrayList<>();
        Map<UUID, BigDecimal> balances = new HashMap<>();
        for (Account account : accounts) {
            // The one "counted" rule, shared with Home: open that day, home currency, no open
            // duplicate question.
            if (!NetWorthCounting.counted(account, homeCurrency, date)) {
                continue;
            }
            BigDecimal balance = onTheDay.get(account.id());
            if (balance == null && isToday) {
                // Today's row may not be written yet, so use the latest balance, as Home does.
                balance = account.balance();
            }
            if (balance == null && !isToday) {
                // No row on a past day: as far as the data shows, the account wasn't there yet.
                continue;
            }
            counted.add(account);
            if (balance != null) {
                balances.put(account.id(), balance);
            }
        }
        return new CountedDay(counted, balances);
    }

    /** One day's facts; {@code date} must be inside the range the context was loaded for. */
    RankFacts factsFor(Context context, LocalDate date) {
        RankRules rules = context.rules();
        boolean isToday = date.equals(context.today());
        CountedDay day = countedOn(context, date);
        Set<UUID> countsTowardLegend =
                LegendAssets.counting(context.residenceAnswered(), day.accounts());

        boolean hasEmergencyFundAccount = false;
        List<FactAccount> factAccounts = new ArrayList<>();
        for (Account account : day.accounts()) {
            factAccounts.add(
                    new FactAccount(
                            account.id(),
                            account.kind(),
                            account.emergencyFund(),
                            countsTowardLegend.contains(account.id()),
                            isToday && context.staleToday().contains(account.id())));
            if (account.kind() == AccountKind.CASH && account.emergencyFund()) {
                hasEmergencyFundAccount = true;
            }
        }
        DayBalances balances = balances(day, context.residenceAnswered(), rules.preTaxDiscount());

        List<YearMonth> months =
                SpendingMonths.eligible(
                        YearMonth.from(date),
                        context.earliestTransaction().orElse(null),
                        rules.averageMonths());

        return new RankFacts(
                !day.accounts().isEmpty(),
                hasEmergencyFundAccount,
                balances.emergencyFund(),
                balances.debts(),
                averageSpending(context, months, Set.of()),
                averageSpending(context, months, SpendingMonths.DEBT_PAYMENT_KEYS),
                factAccounts,
                investing(context, date),
                balances.investedAssets(),
                investedAssetsAverage(context, date, balances.investedAssets()),
                LegendAssets.unchosenProperty(context.residenceAnswered(), day.accounts())
                        .orElse(null),
                LegendAssets.unlinkedRental(context.residenceAnswered(), day.accounts())
                        .orElse(null));
    }

    /**
     * What a date estimate reads for {@code date} besides the facts, from the same loaded context:
     * no further reads.
     */
    RankToday.Flows flows(Context context, LocalDate date) {
        DayBalances balances =
                balances(
                        countedOn(context, date),
                        context.residenceAnswered(),
                        context.rules().preTaxDiscount());
        List<YearMonth> months =
                SpendingMonths.eligible(
                        YearMonth.from(date),
                        context.earliestTransaction().orElse(null),
                        context.rules().averageMonths());
        return new RankToday.Flows(
                balances.growingAssets(),
                context.monthlyContributions(),
                months,
                context.monthlyTotals());
    }

    /**
     * The balance-based numbers of one day.
     *
     * @param emergencyFund counted cash marked as the emergency fund
     * @param debts every counted debt with a balance, with {@link CardDebt}'s answer
     * @param investedAssets Legend's total, from {@link LegendAssets}
     * @param growingAssets the part of it that is investment, retirement, HSA, and crypto balances:
     *     the part a projection grows at the assumed rate
     */
    record DayBalances(
            BigDecimal emergencyFund,
            List<Debt> debts,
            BigDecimal investedAssets,
            BigDecimal growingAssets) {}

    /** One counted day's balance-based numbers. Pure. */
    static DayBalances balances(
            CountedDay day, boolean residenceAnswered, BigDecimal preTaxDiscount) {
        BigDecimal emergencyFund = zero();
        BigDecimal growing = zero();
        List<Debt> debts = new ArrayList<>();
        for (Account account : day.accounts()) {
            BigDecimal balance = day.balances().get(account.id());
            if (balance == null) {
                continue; // a new account with no balance yet adds nothing
            }
            switch (account.kind()) {
                case CASH -> {
                    if (account.emergencyFund()) {
                        emergencyFund = emergencyFund.add(balance);
                    }
                }
                case DEBT -> debts.add(debt(account, balance));
                case INVESTMENT, RETIREMENT, HSA, CRYPTO ->
                        growing =
                                growing.add(LegendAssets.counts(account, balance, preTaxDiscount));
                case PROPERTY, OTHER_ASSET -> {} // Diamond to Legend, through LegendAssets
            }
        }
        return new DayBalances(
                emergencyFund,
                List.copyOf(debts),
                LegendAssets.total(
                        residenceAnswered, day.accounts(), day.balances(), preTaxDiscount),
                growing);
    }

    /**
     * Platinum's window for {@code date}, by its measure: the last complete calendar month, or the
     * rule's days ending on the date. Empty when the oldest transaction is after the window's first
     * day (or there are none), because a part-empty window would read as low income and investing.
     */
    private static Optional<HabitWindow> investing(Context context, LocalDate date) {
        RankRules rules = context.rules();
        LocalDate from = investingStart(date, rules);
        LocalDate to;
        BigDecimal entered;
        if (rules.measure(Rank.PLATINUM) == Measure.CALENDAR_MONTH) {
            to = YearMonth.from(from).atEndOfMonth();
            // A whole month: the entered monthly amount counts once.
            entered = context.monthlyContributions();
        } else {
            to = date;
            entered = entered(context.monthlyContributions(), rules.windowDays(Rank.PLATINUM));
        }
        Optional<LocalDate> earliest = context.earliestTransaction();
        if (earliest.isEmpty() || earliest.get().isAfter(from)) {
            return Optional.empty();
        }
        // Seen transfers plus the entered contributions are invested. Payroll deductions and the
        // employer match never reach a bank deposit, so the entered amount joins income as well
        // (an approximation of contributions over gross pay), but only when paychecks were seen:
        // with none, income stays zero and Platinum reads "needs income".
        BigDecimal deposits = total(context.incomeByDay(), from, to);
        BigDecimal income = deposits.signum() > 0 ? deposits.add(entered) : deposits;
        return Optional.of(
                new HabitWindow(
                        from, to, income, total(context.investedByDay(), from, to).add(entered)));
    }

    /** The first day of Platinum's window for {@code date}. */
    private static LocalDate investingStart(LocalDate date, RankRules rules) {
        if (rules.measure(Rank.PLATINUM) == Measure.CALENDAR_MONTH) {
            return YearMonth.from(date).minusMonths(1).atDay(1);
        }
        // Rolling: the window ends on the date and counts both ends.
        return date.minusDays(rules.windowDays(Rank.PLATINUM) - 1L);
    }

    /**
     * The average of invested assets that Diamond to Legend read: the mean of each day's total over
     * their shared window. Days with no balances at all (before the first snapshot) are left out of
     * the mean. When none of them averages, today's total.
     */
    private static BigDecimal investedAssetsAverage(
            Context context, LocalDate date, BigDecimal investedAssetsToday) {
        OptionalInt window = context.rules().sharedWindowDays();
        if (window.isEmpty()) {
            return investedAssetsToday;
        }
        BigDecimal sum = BigDecimal.ZERO;
        int days = 0;
        for (int i = 0; i < window.getAsInt(); i++) {
            Optional<BigDecimal> day = investedAssetsOn(context, date.minusDays(i));
            if (day.isPresent()) {
                sum = sum.add(day.get());
                days++;
            }
        }
        if (days == 0) {
            return investedAssetsToday;
        }
        return sum.divide(BigDecimal.valueOf(days), 2, RoundingMode.HALF_UP);
    }

    /**
     * One day's invested-assets total, added up once per run; empty when no account has a balance.
     */
    private static Optional<BigDecimal> investedAssetsOn(Context context, LocalDate date) {
        // computeIfAbsent fills the cache on the first ask, like a memoized function in JS.
        return context.investedAssetsByDay()
                .computeIfAbsent(
                        date,
                        d -> {
                            CountedDay day = countedOn(context, d);
                            if (day.balances().isEmpty()) {
                                return Optional.empty();
                            }
                            return Optional.of(
                                    LegendAssets.total(
                                            context.residenceAnswered(),
                                            day.accounts(),
                                            day.balances(),
                                            context.rules().preTaxDiscount()));
                        });
    }

    /** The sum of the days from {@code from} through {@code to}; zero when there are none. */
    private static BigDecimal total(
            NavigableMap<LocalDate, BigDecimal> byDay, LocalDate from, LocalDate to) {
        // subMap is a view of the keys in that span (both ends included here), like filtering a
        // sorted array by a range without copying it.
        return byDay.subMap(from, true, to, true).values().stream().reduce(zero(), BigDecimal::add);
    }

    /**
     * Entered monthly contributions over a window of {@code days}: the monthly amount times the
     * days over 30 (months to two places).
     */
    static BigDecimal entered(BigDecimal monthly, int days) {
        BigDecimal months =
                BigDecimal.valueOf(days).divide(BigDecimal.valueOf(30), 2, RoundingMode.HALF_UP);
        return monthly.multiply(months).setScale(2, RoundingMode.HALF_UP);
    }

    private static Debt debt(Account account, BigDecimal balance) {
        return new Debt(
                account.id(),
                account.debtType(),
                balance,
                account.apr(),
                CardDebt.isDebt(
                        account.debtType(),
                        balance,
                        account.paysInFull(),
                        account.lastStatementBalance(),
                        account.lastPaymentAmount(),
                        account.lastStatementInterest()));
    }

    /** A month with no rows in {@code monthly_totals} had no spending: it counts as zero. */
    private static Optional<BigDecimal> averageSpending(
            Context context, List<YearMonth> months, Set<String> withoutKeys) {
        return SpendingMonths.average(
                months.stream()
                        .map(month -> context.monthlyTotals().getOrDefault(month, List.of()))
                        .map(totals -> SpendingMonths.spending(totals, withoutKeys))
                        .toList(),
                context.rules().minMonths());
    }

    private static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(2);
    }
}
