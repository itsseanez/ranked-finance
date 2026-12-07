package com.rankedfinance.ranks;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NetWorthCounting;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import com.rankedfinance.networth.NetWorthMath;
import com.rankedfinance.ranks.RankFacts.Debt;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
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
     * Everything a run of days reads, loaded once so a replay over years asks the database a fixed
     * number of times, not once per day: the accounts, the rules, the monthly totals every day in
     * the range can need, each day's balances, and each day's income and money invested (reaching
     * back one window before the first day).
     */
    record Context(
            UUID userId,
            LocalDate today,
            String homeCurrency,
            List<Account> accounts,
            RankRules rules,
            Optional<LocalDate> earliestTransaction,
            Map<YearMonth, List<MonthTotal>> monthlyTotals,
            Map<LocalDate, Map<UUID, BigDecimal>> balancesByDay,
            NavigableMap<LocalDate, BigDecimal> incomeByDay,
            NavigableMap<LocalDate, BigDecimal> investedByDay,
            BigDecimal monthlyContributions) {}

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
        // The oldest day reads as many months before it as the median does; the newest reads up
        // to last month.
        YearMonth firstMonth = YearMonth.from(from).minusMonths(rules.medianMonths());
        YearMonth lastMonth = YearMonth.from(to).minusMonths(1);
        // The oldest day's income window starts this far back.
        LocalDate firstWindowDay = windowStart(from, rules);
        return new Context(
                userId,
                today,
                users.homeCurrency(userId),
                accounts.findAll(userId),
                rules,
                repository.earliestTransaction(userId),
                monthlyTotals.forMonths(userId, firstMonth, lastMonth),
                repository.balancesByDay(userId, from, to),
                repository.incomeByDay(userId, firstWindowDay, to),
                repository.investedByDay(userId, firstWindowDay, to),
                repository.monthlyContributions(userId));
    }

    /** One day's facts; {@code date} must be inside the range the context was loaded for. */
    RankFacts factsFor(Context context, LocalDate date) {
        RankRules rules = context.rules();
        Map<UUID, BigDecimal> onTheDay = context.balancesByDay().getOrDefault(date, Map.of());
        boolean isToday = date.equals(context.today());

        boolean hasCountedAccount = false;
        boolean hasEmergencyFundAccount = false;
        BigDecimal emergencyFund = zero();
        BigDecimal brokerage = zero();
        BigDecimal netWorth = zero();
        BigDecimal investedAssets = zero();
        List<Debt> debts = new ArrayList<>();

        for (Account account : context.accounts()) {
            // The one "counted" rule, shared with Home: open that day, home currency, no open
            // duplicate question.
            if (!NetWorthCounting.counted(account, context.homeCurrency(), date)) {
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
            hasCountedAccount = true;
            AccountKind kind = account.kind();
            if (kind == AccountKind.CASH && account.emergencyFund()) {
                hasEmergencyFundAccount = true;
            }
            if (balance == null) {
                continue; // a new account with no balance yet adds nothing
            }
            netWorth =
                    netWorth.add(
                            NetWorthMath.signed(kind.name().toLowerCase(Locale.ROOT), balance));
            switch (kind) {
                case CASH -> {
                    investedAssets = investedAssets.add(balance);
                    if (account.emergencyFund()) {
                        emergencyFund = emergencyFund.add(balance);
                    }
                }
                case INVESTMENT -> {
                    investedAssets = investedAssets.add(balance);
                    brokerage = brokerage.add(balance);
                }
                case RETIREMENT, HSA, CRYPTO -> investedAssets = investedAssets.add(balance);
                case DEBT -> debts.add(debt(account, balance));
                case PROPERTY, OTHER_ASSET -> {} // net worth only
            }
        }

        List<YearMonth> months =
                SpendingMonths.eligible(
                        YearMonth.from(date),
                        context.earliestTransaction().orElse(null),
                        rules.medianMonths());
        LocalDate windowStart = windowStart(date, rules);
        // Seen transfers in the window, plus the entered contributions for the window's length.
        BigDecimal invested =
                total(context.investedByDay(), windowStart, date)
                        .add(entered(context.monthlyContributions(), rules.windowDays()));

        return new RankFacts(
                hasCountedAccount,
                hasEmergencyFundAccount,
                emergencyFund,
                brokerage,
                debts,
                medianSpending(context, months, Set.of()),
                medianSpending(context, months, SpendingMonths.DEBT_PAYMENT_KEYS),
                total(context.incomeByDay(), windowStart, date),
                invested,
                netWorth,
                investedAssets);
    }

    /** The window ends on {@code date} and counts both ends. */
    private static LocalDate windowStart(LocalDate date, RankRules rules) {
        return date.minusDays(rules.windowDays() - 1L);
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
    private static Optional<BigDecimal> medianSpending(
            Context context, List<YearMonth> months, Set<String> withoutKeys) {
        return SpendingMonths.median(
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
