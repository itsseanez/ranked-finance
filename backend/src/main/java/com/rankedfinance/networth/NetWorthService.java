package com.rankedfinance.networth;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountGroups;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NetWorthCounting;
import com.rankedfinance.accounts.UpdateReminders;
import com.rankedfinance.households.HouseholdRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class NetWorthService {

    private static final List<String> GROUP_KEYS = AccountGroups.KEYS;
    private static final LocalDate EARLIEST = LocalDate.of(1900, 1, 1);
    // 30 days back plus today: 31 daily points.
    private static final int SPARKLINE_DAYS = 30;

    private final AccountRepository accounts;
    private final NetWorthRepository repository;
    private final HouseholdRepository households;
    private final Clock clock;

    public NetWorthService(
            AccountRepository accounts,
            NetWorthRepository repository,
            HouseholdRepository households,
            Clock clock) {
        this.accounts = accounts;
        this.repository = repository;
        this.households = households;
        this.clock = clock;
    }

    /** Today in the household's time zone, never the server's. */
    private LocalDate today(UUID householdId) {
        return LocalDate.now(clock.withZone(households.timeZone(householdId)));
    }

    private static boolean open(Account a, LocalDate today) {
        return NetWorthCounting.open(a, today);
    }

    private static boolean counted(Account a, String home, LocalDate today) {
        return NetWorthCounting.counted(a, home, today);
    }

    /** Shown in the panel and in /net-worth's groups: open on the day and not hidden. */
    private static boolean listed(Account a, LocalDate today) {
        return open(a, today) && !a.hidden();
    }

    private static String group(Account a) {
        return AccountGroups.of(a.kind(), a.debtType());
    }

    private static String money(BigDecimal value) {
        return value == null ? null : value.setScale(2).toPlainString();
    }

    private static String kind(Account a) {
        return a.kind().name().toLowerCase(Locale.ROOT);
    }

    /**
     * A home's value minus the latest balance of the loan linked to it; null without a value or a
     * linked loan. A loan that is closed or not counted (an open duplicate question, the other
     * currency) is no longer owed against the home, so equity is the whole value.
     */
    private static String equity(Account a, Map<UUID, Account> byId, String home, LocalDate today) {
        if (a.kind() != AccountKind.PROPERTY || a.linkedLoanId() == null || a.balance() == null) {
            return null;
        }
        Account loan = byId.get(a.linkedLoanId());
        if (loan == null) {
            return null;
        }
        if (!counted(loan, home, today) || loan.balance() == null) {
            return money(a.balance());
        }
        return money(a.balance().subtract(loan.balance()));
    }

    /**
     * The live household total: every counted account's latest balance, so a change shows at once.
     * Only shared accounts count (NetWorthCounting), whoever asks. The groups list the accounts the
     * viewer sees, so their own private accounts appear in their panel, not counted ("private").
     */
    public NetWorthResponse netWorth(UUID householdId, UUID viewerId) {
        return netWorth(householdId, accounts.findAll(householdId, viewerId));
    }

    private NetWorthResponse netWorth(UUID householdId, List<Account> all) {
        LocalDate today = today(householdId);
        String home = households.homeCurrency(householdId);
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        Map<String, List<NetWorthAccount>> listed = new LinkedHashMap<>();
        for (String key : GROUP_KEYS) {
            totals.put(key, BigDecimal.ZERO.setScale(2));
            listed.put(key, new ArrayList<>());
        }
        Map<UUID, Account> byId = new HashMap<>();
        all.forEach(a -> byId.put(a.id(), a));
        for (Account a : all) {
            if (!open(a, today)) {
                continue;
            }
            String kind = kind(a);
            String group = group(a);
            boolean counted = counted(a, home, today);
            if (counted && a.balance() != null) {
                totals.merge(group, NetWorthMath.signed(kind, a.balance()), BigDecimal::add);
            }
            if (listed(a, today)) {
                listed.get(group)
                        .add(
                                new NetWorthAccount(
                                        a.id(),
                                        a.name(),
                                        a.institutionName(),
                                        a.connectionId(),
                                        kind,
                                        money(a.balance()),
                                        a.currency(),
                                        a.balanceAsOf(),
                                        UpdateReminders.needsUpdate(a, today),
                                        a.connectionStatus(),
                                        counted,
                                        NetWorthCounting.notCountedReason(a, home),
                                        equity(a, byId, home, today)));
            }
        }
        BigDecimal total =
                totals.values().stream().reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        String change = weekChange(householdId, all, home, today);
        List<NetWorthGroup> groups =
                GROUP_KEYS.stream()
                        .map(
                                key ->
                                        new NetWorthGroup(
                                                key,
                                                money(totals.get(key)),
                                                listed.get(key).size(),
                                                listed.get(key)))
                        .toList();
        return new NetWorthResponse(money(total), change, home, groups);
    }

    /**
     * Live minus seven days ago, over the accounts that count today and already had a row then, so
     * adding an account never looks like a gain and a closed one never like a loss. Null when no
     * account is in both.
     */
    private String weekChange(UUID householdId, List<Account> all, String home, LocalDate today) {
        Map<UUID, BigDecimal> then = repository.balancesOn(householdId, today.minusDays(7));
        BigDecimal change = BigDecimal.ZERO.setScale(2);
        boolean any = false;
        for (Account a : all) {
            BigDecimal before = then.get(a.id());
            if (before == null || a.balance() == null || !counted(a, home, today)) {
                continue;
            }
            String kind = kind(a);
            change =
                    change.add(NetWorthMath.signed(kind, a.balance()))
                            .subtract(NetWorthMath.signed(kind, before));
            any = true;
        }
        return any ? money(change) : null;
    }

    /** The household's daily (or weekly) closing totals, ending with today's live total. */
    public NetWorthHistoryResponse history(UUID householdId, NetWorthRange range) {
        return history(householdId, range, null);
    }

    /** Same, for one account group (an AccountGroups key); a null group is everything. */
    public NetWorthHistoryResponse history(UUID householdId, NetWorthRange range, String group) {
        LocalDate today = today(householdId);
        String home = households.homeCurrency(householdId);
        LocalDate yesterday = today.minusDays(1);
        LocalDate from = range.from(today);
        List<NetWorthPoint> points = new ArrayList<>();
        for (NetWorthRepository.Day day :
                repository.history(
                        householdId,
                        home,
                        from == null ? EARLIEST : from,
                        yesterday,
                        range.stepDays(),
                        group)) {
            points.add(new NetWorthPoint(day.date(), money(day.value()), day.derived()));
        }
        NetWorthResponse live = netWorth(householdId, accounts.findShared(householdId));
        String liveTotal =
                group == null
                        ? live.total()
                        : live.groups().stream()
                                .filter(g -> g.key().equals(group))
                                .findFirst()
                                .map(NetWorthGroup::total)
                                .orElse(money(BigDecimal.ZERO));
        points.add(new NetWorthPoint(today, liveTotal, false));
        return new NetWorthHistoryResponse(range.key(), points);
    }

    /**
     * The last 30 days in the household's time zone, ending with today's live balances: a line per
     * account /net-worth lists for this viewer, and a line per group that has a counted (shared)
     * account today.
     */
    public SparklinesResponse sparklines(UUID householdId, UUID viewerId) {
        LocalDate today = today(householdId);
        LocalDate from = today.minusDays(SPARKLINE_DAYS);
        String home = households.homeCurrency(householdId);
        List<Account> all = accounts.findAll(householdId, viewerId);

        Map<UUID, NavigableMap<LocalDate, BigDecimal>> snapshots =
                repository.accountSnapshots(householdId, viewerId, from, today);
        List<SparklinesResponse.AccountSparkline> lines = new ArrayList<>();
        for (Account a : all) {
            if (!listed(a, today)) {
                continue;
            }
            List<BigDecimal> points =
                    Sparklines.fill(
                            from,
                            today,
                            snapshots.getOrDefault(a.id(), new TreeMap<>()),
                            a.balance());
            lines.add(
                    new SparklinesResponse.AccountSparkline(
                            a.id(), strings(points), Sparklines.percent(points)));
        }

        // Today's live sum per group, raw (debts positive), over the accounts that count today.
        Map<String, BigDecimal> live = new LinkedHashMap<>();
        for (Account a : all) {
            if (counted(a, home, today)) {
                live.merge(
                        group(a),
                        a.balance() == null ? BigDecimal.ZERO.setScale(2) : a.balance(),
                        BigDecimal::add);
            }
        }
        Map<String, NavigableMap<LocalDate, BigDecimal>> days =
                repository.groupDays(householdId, home, from, today.minusDays(1));
        List<SparklinesResponse.GroupSparkline> groups = new ArrayList<>();
        for (String key : GROUP_KEYS) {
            if (!live.containsKey(key)) {
                continue;
            }
            List<BigDecimal> points =
                    Sparklines.fill(
                            from, today, days.getOrDefault(key, new TreeMap<>()), live.get(key));
            groups.add(
                    new SparklinesResponse.GroupSparkline(
                            key, strings(points), Sparklines.percent(points)));
        }
        return new SparklinesResponse(from, today, lines, groups);
    }

    private static List<String> strings(List<BigDecimal> points) {
        return points.stream().map(NetWorthService::money).toList();
    }
}
