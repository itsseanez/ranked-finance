package com.rankedfinance.ranks;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NetWorthCounting;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import com.rankedfinance.ranks.RankFacts.Debt;
import com.rankedfinance.ranks.RankFacts.FactAccount;
import com.rankedfinance.user.HouseholdRepository;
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
     * one averaging window of Diamond to Legend before the first day), the entered monthly
     * contributions, and which linked accounts are stale today. {@code investedAssetsByDay} is a
     * cache filled lazily, so each day's total is added up once however many windows read it.
     */
    record Context(
            UUID householdId,
            LocalDate today,
            String homeCurrency,
            List<Account> accounts,
            boolean residenceAnswered,
            RankRules rules,
            Optional<LocalDate> earliestTransaction,
            Map<YearMonth, List<MonthTotal>> monthlyTotals,
            Map<LocalDate, Map<UUID, BigDecimal>> balancesByDay,
            BigDecimal monthlyContributions,
            Set<UUID> staleToday,
            Map<LocalDate, Optional<BigDecimal>> investedAssetsByDay) {}

    private final RankFactsRepository repository;
    private final RankDefinitions definitions;
    private final AccountRepository accounts;
    private final MonthlyTotalsRepository monthlyTotals;
    private final HouseholdRepository households;
    private final Clock clock;

    public RankFactsService(
            RankFactsRepository repository,
            RankDefinitions definitions,
            AccountRepository accounts,
            MonthlyTotalsRepository monthlyTotals,
            HouseholdRepository households,
            Clock clock) {
        this.repository = repository;
        this.definitions = definitions;
        this.accounts = accounts;
        this.monthlyTotals = monthlyTotals;
        this.households = households;
        this.clock = clock;
    }

    public RankFacts factsFor(UUID householdId, LocalDate date) {
        // "Today" is the household's date, not the server's.
        LocalDate today = LocalDate.now(clock.withZone(households.timeZone(householdId)));
        return factsFor(context(householdId, today, date, date), date);
    }

    /**
     * Loads what every day from {@code from} through {@code to} shares. The caller passes the
     * household's {@code today}, so one run reads the clock once and can't straddle midnight. Only
     * the household's shared accounts are read: a private account counts toward no rank.
     */
    Context context(UUID householdId, LocalDate today, LocalDate from, LocalDate to) {
        RankRules rules = definitions.rules();
        // The oldest day reads as many months before it as the average does; the newest reads up
        // to last month.
        YearMonth firstMonth = YearMonth.from(from).minusMonths(rules.averageMonths());
        YearMonth lastMonth = YearMonth.from(to).minusMonths(1);
        // The average of daily balances that Diamond to Legend share starts this far back.
        LocalDate firstBalanceDay = from;
        OptionalInt window = rules.sharedWindowDays();
        if (window.isPresent()) {
            firstBalanceDay = from.minusDays(window.getAsInt() - 1L);
        }
        List<Account> all = accounts.findShared(householdId);
        return new Context(
                householdId,
                today,
                households.homeCurrency(householdId),
                all,
                // From the household's answer and every shared account, not one day's counted
                // list: a sold residence, or a day before its first row, still leaves the rentals
                // counting.
                LegendAssets.residenceAnswered(households.ownsNoHome(householdId), all),
                rules,
                repository.earliestTransaction(householdId),
                monthlyTotals.forMonths(householdId, firstMonth, lastMonth),
                repository.balancesByDay(householdId, firstBalanceDay, to),
                repository.monthlyContributions(householdId),
                repository.staleAccountIds(householdId, clock.instant().minus(STALE_AFTER)),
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

    private static Optional<BigDecimal> averageSpending(
            Context context, List<YearMonth> months, Set<String> withoutKeys) {
        return averageSpending(
                context.monthlyTotals(), months, withoutKeys, context.rules().minMonths());
    }

    /**
     * The average spending of {@code months}, without the categories in {@code withoutKeys}. A
     * month with no rows in {@code monthly_totals} had no spending: it counts as zero. Pure.
     */
    static Optional<BigDecimal> averageSpending(
            Map<YearMonth, List<MonthTotal>> monthlyTotals,
            List<YearMonth> months,
            Set<String> withoutKeys,
            int minMonths) {
        return SpendingMonths.average(
                months.stream()
                        .map(month -> monthlyTotals.getOrDefault(month, List.of()))
                        .map(totals -> SpendingMonths.spending(totals, withoutKeys))
                        .toList(),
                minMonths);
    }

    private static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(2);
    }
}
