package com.rankedfinance.demo;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.NewAsset;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.CategorizationService;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.categories.TransferService;
import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.demo.DemoData.Account;
import com.rankedfinance.demo.DemoData.Transaction;
import com.rankedfinance.plan.PlanRepository;
import com.rankedfinance.ranks.RankDaily;
import com.rankedfinance.sync.NewTransaction;
import com.rankedfinance.sync.TransactionRepository;
import com.rankedfinance.user.UserRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Writes the demo person for the install's owner when the dev profile starts with {@code
 * --seed-demo}. An {@link ApplicationRunner} runs once after the app has started, like a startup
 * hook in Node; this one does nothing without the flag.
 *
 * <p>Refuses (throws, so startup fails and the command exits non-zero) when there is no owner or
 * the owner already has an account: it only ever fills an empty install. Everything is written in
 * one transaction, and the pipeline (categories, transfer suggestions, monthly totals) is called
 * directly rather than through events, so it runs exactly once. Last of all, the daily rank
 * evaluation is replayed over every day of the history, so the demo person has a real rank history.
 */
@Component
@Profile("dev")
class DemoSeeder implements ApplicationRunner {

    static final long SEED = 42;
    static final int YEARS = 10;

    private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);

    private final UserRepository users;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final CategorizationService categorization;
    private final TransferService transfers;
    private final MonthlyTotalsRepository monthlyTotals;
    private final PlanRepository plan;
    private final RankDaily rankDaily;
    private final TransactionTemplate transaction;
    private final Clock clock;

    DemoSeeder(
            UserRepository users,
            AccountRepository accounts,
            TransactionRepository transactions,
            CategorizationService categorization,
            TransferService transfers,
            MonthlyTotalsRepository monthlyTotals,
            PlanRepository plan,
            RankDaily rankDaily,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.users = users;
        this.accounts = accounts;
        this.transactions = transactions;
        this.categorization = categorization;
        this.transfers = transfers;
        this.monthlyTotals = monthlyTotals;
        this.plan = plan;
        this.rankDaily = rankDaily;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (args.containsOption("seed-demo")) {
            seed(YEARS);
        }
    }

    /** A debt the persona gave no type would be ranked as the wrong kind, so refuse it. */
    private static DebtType debtType(Account a) {
        if (a.kind() == AccountKind.DEBT && a.debtType() == null) {
            throw new IllegalStateException("Demo debt without a type: " + a.key());
        }
        return a.debtType();
    }

    private record Counts(int accounts, int transactions, int snapshots) {}

    /** Package-private so tests can seed a shorter history. */
    void seed(int years) {
        long started = System.nanoTime();
        // TransactionTemplate runs the callback in one database transaction: commit on return,
        // roll back if it throws. (Calling an @Transactional method on this would skip Spring's
        // proxy, so the template is used instead.)
        // Row-level security (ADR 0030) admits only the household on the connection, so the
        // transaction opens inside the owner's household. users has no policy.
        UUID owner = theOwner();
        UUID household = users.currentHouseholdId(owner).orElseThrow();
        Counts counts =
                HouseholdContext.call(
                        household,
                        () -> transaction.execute(status -> write(owner, household, years)));
        long millis = (System.nanoTime() - started) / 1_000_000;
        log.info(
                "Demo data seeded: {} accounts, {} transactions, {} balance snapshots in {} ms",
                counts.accounts(),
                counts.transactions(),
                counts.snapshots(),
                millis);
    }

    /** The install's one person, whose household first-run setup created. */
    private UUID theOwner() {
        List<UUID> owners = users.allIds();
        if (owners.size() != 1) {
            throw new IllegalStateException(
                    "Demo data needs the owner: finish first-run setup, then run --seed-demo.");
        }
        return owners.getFirst();
    }

    // The owner's household (Task 16 seeds per household).
    private Counts write(UUID owner, UUID household, int years) {
        if (!accounts.findAll(household, owner).isEmpty()) {
            throw new IllegalStateException(
                    "Demo data is only written to an install with no accounts; this owner has some.");
        }
        LocalDate today = LocalDate.now(clock.withZone(users.timeZone(owner)));
        String currency = users.homeCurrency(owner);
        DemoData data = DemoPersona.generate(SEED, today, years);

        Map<String, UUID> ids = new HashMap<>();
        int snapshots = 0;
        for (Account a : data.accounts()) {
            if (a.kind() == AccountKind.PROPERTY || a.kind() == AccountKind.OTHER_ASSET) {
                // The loan is generated before the home, so its id is known by now.
                UUID id =
                        accounts.insertAsset(
                                household,
                                owner,
                                new NewAsset(
                                        a.name(),
                                        a.kind(),
                                        currency,
                                        UpdateReminder.NEVER,
                                        null,
                                        a.valuationSource(),
                                        null,
                                        null,
                                        a.valuationSource() == null ? null : a.balances().lastKey(),
                                        a.linkedLoanKey() == null
                                                ? null
                                                : ids.get(a.linkedLoanKey())));
                accounts.insertSnapshots(household, id, a.balances());
                snapshots += a.balances().size();
                ids.put(a.key(), id);
                if (a.kind() == AccountKind.PROPERTY) {
                    accounts.setPrimaryResidence(household, id, true);
                }
                continue;
            }
            UUID id =
                    accounts.insertManual(
                            household,
                            owner,
                            new NewManualAccount(
                                    a.name(),
                                    a.institution(),
                                    a.mask(),
                                    a.kind(),
                                    currency,
                                    a.apr(),
                                    null,
                                    UpdateReminder.NEVER,
                                    debtType(a)));
            if (a.paysInFull() || a.emergencyFund() || a.monthlyContribution() != null) {
                accounts.setFacts(
                        household,
                        id,
                        a.debtType(),
                        a.paysInFull(),
                        a.emergencyFund(),
                        a.monthlyContribution());
            }
            if (a.hidden()) {
                accounts.update(
                        household,
                        id,
                        a.name(),
                        a.institution(),
                        a.mask(),
                        a.apr(),
                        null,
                        UpdateReminder.NEVER,
                        true);
            }
            if (a.closedOn() != null) {
                accounts.setClosedOn(household, id, a.closedOn());
            }
            accounts.insertSnapshots(household, id, a.balances());
            snapshots += a.balances().size();
            ids.put(a.key(), id);
        }

        List<NewTransaction> rows =
                data.transactions().stream()
                        .map(
                                (Transaction t) ->
                                        new NewTransaction(
                                                ids.get(t.accountKey()),
                                                t.sourceId(),
                                                t.date(),
                                                t.amount(),
                                                currency,
                                                t.description(),
                                                t.merchant()))
                        .toList();
        List<UUID> inserted = transactions.insertBatch(household, rows);

        categorization.recategorizeAll(household);
        // In date-ordered chunks, so each call's window stays small.
        transfers.suggestInChunks(household, inserted);
        Set<YearMonth> months = new HashSet<>();
        for (YearMonth m = YearMonth.from(today.minusYears(years));
                !m.isAfter(YearMonth.from(today));
                m = m.plusMonths(1)) {
            months.add(m);
        }
        monthlyTotals.recompute(household, months);

        for (DemoData.Goal g : data.goals()) {
            plan.insertGoal(
                    household, g.name(), g.targetAmount(), g.targetDate(), null, g.afterRank());
        }

        // Last, because each day's rank reads the balances, categories, and monthly totals above.
        // It joins this transaction, so a failed replay leaves no demo data behind.
        LocalDate firstDay =
                data.accounts().stream()
                        .filter(a -> !a.balances().isEmpty())
                        .map(a -> a.balances().firstKey())
                        .min(LocalDate::compareTo)
                        .orElseThrow();
        rankDaily.replay(household, firstDay, today);
        return new Counts(data.accounts().size(), inserted.size(), snapshots);
    }
}
