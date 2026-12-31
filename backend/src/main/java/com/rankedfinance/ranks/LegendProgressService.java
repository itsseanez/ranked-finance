package com.rankedfinance.ranks;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import com.rankedfinance.user.HouseholdRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The household's {@link LegendProgress} on chosen days, for the yearly recap. The same counted
 * accounts, assets, and average spending as {@link RankFactsService} (a test keeps them equal), but
 * it reads balances for those days only, not every day between them. It only reads.
 */
@Service
public class LegendProgressService {

    private final RankFactsRepository repository;
    private final RankDefinitions definitions;
    private final AccountRepository accounts;
    private final MonthlyTotalsRepository monthlyTotals;
    private final HouseholdRepository households;
    private final Clock clock;

    public LegendProgressService(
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

    public LegendProgress legendProgress(UUID householdId, LocalDate date) {
        return legendProgress(householdId, List.of(date)).getFirst();
    }

    /** One result per date, in the order asked for. Everything but the balances is read once. */
    public List<LegendProgress> legendProgress(UUID householdId, List<LocalDate> dates) {
        if (dates.isEmpty()) {
            return List.of();
        }
        // "Today" is the household's date, not the server's.
        LocalDate today = LocalDate.now(clock.withZone(households.timeZone(householdId)));
        RankRules rules = definitions.rules();
        String homeCurrency = households.homeCurrency(householdId);
        List<Account> all = accounts.findShared(householdId);
        boolean residenceAnswered =
                LegendAssets.residenceAnswered(households.ownsNoHome(householdId), all);
        LocalDate earliest = repository.earliestTransaction(householdId).orElse(null);
        YearMonth firstMonth =
                YearMonth.from(dates.stream().min(LocalDate::compareTo).orElseThrow())
                        .minusMonths(rules.averageMonths());
        YearMonth lastMonth =
                YearMonth.from(dates.stream().max(LocalDate::compareTo).orElseThrow())
                        .minusMonths(1);
        Map<YearMonth, List<MonthTotal>> totals =
                monthlyTotals.forMonths(householdId, firstMonth, lastMonth);
        Map<LocalDate, Map<UUID, BigDecimal>> balances =
                repository.balancesOnDates(householdId, dates);

        return dates.stream()
                .map(
                        date -> {
                            RankFactsService.CountedDay day =
                                    RankFactsService.countedOn(
                                            all,
                                            homeCurrency,
                                            balances.getOrDefault(date, Map.of()),
                                            date,
                                            date.equals(today));
                            BigDecimal assets =
                                    day.accounts().isEmpty()
                                            ? null
                                            : LegendAssets.total(
                                                    residenceAnswered,
                                                    day.accounts(),
                                                    day.balances(),
                                                    rules.preTaxDiscount());
                            Optional<BigDecimal> spending =
                                    RankFactsService.averageSpending(
                                            totals,
                                            SpendingMonths.eligible(
                                                    YearMonth.from(date),
                                                    earliest,
                                                    rules.averageMonths()),
                                            SpendingMonths.DEBT_PAYMENT_KEYS,
                                            rules.minMonths());
                            return LegendProgress.of(
                                    date, assets, spending, rules.spendingMultiple(Rank.LEGEND));
                        })
                .toList();
    }
}
