package com.rankedfinance.networth;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountGroups;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NetWorthCounting;
import com.rankedfinance.accounts.UpdateReminders;
import com.rankedfinance.user.HouseholdRepository;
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

    /** The accounts a view lists and counts: all of them (household), or one person's own. */
    private static List<Account> ownedBy(List<Account> all, UUID ownerId) {
        if (ownerId == null) {
            return all;
        }
        return all.stream().filter(a -> ownerId.equals(a.ownerUserId())).toList();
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
    private static String equity(
            Account a, Map<UUID, Account> byId, String home, LocalDate today, boolean ownView) {
        if (a.kind() != AccountKind.PROPERTY || a.linkedLoanId() == null || a.balance() == null) {
            return null;
        }
        Account loan = byId.get(a.linkedLoanId());
        if (loan == null) {
            return null;
        }
        if (!NetWorthCounting.counted(loan, home, today, ownView) || loan.balance() == null) {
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
        return netWorth(householdId, viewerId, null);
    }

    /**
     * The same for a scope: a null {@code ownerId} is the household view above; otherwise Just me,
     * the accounts that person owns, their private ones counted (other reasons still apply).
     */
    public NetWorthResponse netWorth(UUID householdId, UUID viewerId, UUID ownerId) {
        List<Account> visible = accounts.findAll(householdId, viewerId);
        return netWorth(householdId, ownedBy(visible, ownerId), visible, ownerId != null);
    }

    /**
     * {@code all} are the accounts the view lists and counts; {@code visible} is every account the
     * viewer sees, for a home's linked loan owned by someone else.
     */
    private NetWorthResponse netWorth(
            UUID householdId, List<Account> all, List<Account> visible, boolean ownView) {
        LocalDate today = today(householdId);
        String home = households.homeCurrency(householdId);
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        Map<String, List<NetWorthAccount>> listed = new LinkedHashMap<>();
        for (String key : GROUP_KEYS) {
            totals.put(key, BigDecimal.ZERO.setScale(2));
            listed.put(key, new ArrayList<>());
        }
        Map<UUID, Account> byId = new HashMap<>();
        visible.forEach(a -> byId.put(a.id(), a));
        for (Account a : all) {
            if (!open(a, today)) {
                continue;
            }
            String kind = kind(a);
            String group = group(a);
            boolean counted = NetWorthCounting.counted(a, home, today, ownView);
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
                                        NetWorthCounting.notCountedReason(a, home, ownView),
                                        equity(a, byId, home, today, ownView)));
            }
        }
        BigDecimal total =
                totals.values().stream().reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        String change = weekChange(householdId, all, home, today, ownView);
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
    private String weekChange(
            UUID householdId, List<Account> all, String home, LocalDate today, boolean ownView) {
        Map<UUID, BigDecimal> then = repository.balancesOn(householdId, today.minusDays(7));
        BigDecimal change = BigDecimal.ZERO.setScale(2);
        boolean any = false;
        for (Account a : all) {
            BigDecimal before = then.get(a.id());
            if (before == null
                    || a.balance() == null
                    || !NetWorthCounting.counted(a, home, today, ownView)) {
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
        return history(householdId, null, range, group);
    }

    /** The same for a scope: a null {@code ownerId} is the household; otherwise Just me. */
    public NetWorthHistoryResponse history(
            UUID householdId, UUID ownerId, NetWorthRange range, String group) {
        LocalDate today = today(householdId);
        String home = households.homeCurrency(householdId);
        LocalDate yesterday = today.minusDays(1);
        LocalDate from = range.from(today);
        List<NetWorthPoint> points = new ArrayList<>();
        for (NetWorthRepository.Day day :
                repository.history(
                        householdId,
                        ownerId,
                        home,
                        from == null ? EARLIEST : from,
                        yesterday,
                        range.stepDays(),
                        group)) {
            points.add(new NetWorthPoint(day.date(), money(day.value()), day.derived()));
        }
        NetWorthResponse live;
        if (ownerId == null) {
            List<Account> shared = accounts.findShared(householdId);
            live = netWorth(householdId, shared, shared, false);
        } else {
            // The owner sees all their own accounts, so reading as them finds every owned one.
            List<Account> visible = accounts.findAll(householdId, ownerId);
            live = netWorth(householdId, ownedBy(visible, ownerId), visible, true);
        }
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
        return sparklines(householdId, viewerId, null);
    }

    /**
     * The same for a scope: a null {@code ownerId} is the household; otherwise Just me, a line per
     * account that person owns and group lines over them, private ones counted.
     */
    public SparklinesResponse sparklines(UUID householdId, UUID viewerId, UUID ownerId) {
        LocalDate today = today(householdId);
        LocalDate from = today.minusDays(SPARKLINE_DAYS);
        String home = households.homeCurrency(householdId);
        List<Account> all = ownedBy(accounts.findAll(householdId, viewerId), ownerId);
        boolean ownView = ownerId != null;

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
            if (NetWorthCounting.counted(a, home, today, ownView)) {
                live.merge(
                        group(a),
                        a.balance() == null ? BigDecimal.ZERO.setScale(2) : a.balance(),
                        BigDecimal::add);
            }
        }
        Map<String, NavigableMap<LocalDate, BigDecimal>> days =
                repository.groupDays(householdId, ownerId, home, from, today.minusDays(1));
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
