package com.rankedfinance.demo;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.NewAsset;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.CategorizationService;
import com.rankedfinance.categories.CategoryRuleRepository;
import com.rankedfinance.categories.MerchantKey;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.categories.TagRepository;
import com.rankedfinance.categories.TransferService;
import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.demo.DemoData.Account;
import com.rankedfinance.demo.DemoData.Transaction;
import com.rankedfinance.plan.IncomeSource;
import com.rankedfinance.plan.IncomeSourceRepository;
import com.rankedfinance.plan.IncomeType;
import com.rankedfinance.plan.PaySchedule;
import com.rankedfinance.plan.PlanRepository;
import com.rankedfinance.ranks.RankDaily;
import com.rankedfinance.sync.NewTransaction;
import com.rankedfinance.sync.TransactionRepository;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Writes the demo person into one household when the dev profile starts with {@code --seed-demo}
 * ({@code --seed-demo=<household id>} names the household when the install has several). An {@link
 * ApplicationRunner} runs once after the app has started, like a startup hook in Node; this one
 * does nothing without the flag. The household's first admin owns the demo accounts.
 *
 * <p>Refuses (throws, so startup fails and the command exits non-zero) when there is no household,
 * when there are several and none is named, or when the household already has any account, anyone's
 * and private ones included: it only ever fills an empty household. Everything is written in one
 * transaction, and the pipeline (categories, transfer suggestions, monthly totals) is called
 * directly rather than through events, so it runs exactly once. Last of all, the daily rank
 * evaluation is replayed over every day of the history, so the demo person has a real rank history.
 */
@Component
@Profile("dev")
class DemoSeeder implements ApplicationRunner {

    static final long SEED = 42;
    static final int YEARS = 10;

    private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);

    private final HouseholdRepository households;
    private final MembershipRepository memberships;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final CategorizationService categorization;
    private final TransferService transfers;
    private final MonthlyTotalsRepository monthlyTotals;
    private final TagRepository tags;
    private final CategoryRuleRepository rules;
    private final PlanRepository plan;
    private final IncomeSourceRepository incomeSources;
    private final RankDaily rankDaily;
    private final TransactionTemplate transaction;
    private final Clock clock;

    DemoSeeder(
            HouseholdRepository households,
            MembershipRepository memberships,
            AccountRepository accounts,
            TransactionRepository transactions,
            CategorizationService categorization,
            TransferService transfers,
            MonthlyTotalsRepository monthlyTotals,
            TagRepository tags,
            CategoryRuleRepository rules,
            PlanRepository plan,
            IncomeSourceRepository incomeSources,
            RankDaily rankDaily,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.households = households;
        this.memberships = memberships;
        this.accounts = accounts;
        this.transactions = transactions;
        this.categorization = categorization;
        this.transfers = transfers;
        this.monthlyTotals = monthlyTotals;
        this.tags = tags;
        this.rules = rules;
        this.plan = plan;
        this.incomeSources = incomeSources;
        this.rankDaily = rankDaily;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (args.containsOption("seed-demo")) {
            // "--seed-demo" has no value; "--seed-demo=<id>" has one.
            List<String> named = args.getOptionValues("seed-demo");
            if (named.isEmpty() || named.getFirst().isBlank()) {
                seed(YEARS);
            } else {
                seed(UUID.fromString(named.getFirst()), YEARS);
            }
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

    /** Seeds the install's one household. Package-private so tests can seed a shorter history. */
    void seed(int years) {
        List<UUID> all = households.allIds();
        if (all.isEmpty()) {
            throw new IllegalStateException(
                    "Demo data needs a household: finish first-run setup, then run --seed-demo.");
        }
        if (all.size() > 1) {
            throw new IllegalStateException(
                    "This install has several households; name one with --seed-demo=<household"
                            + " id>.");
        }
        seed(all.getFirst(), years);
    }

    /** Seeds {@code household}, owned by its first admin. */
    void seed(UUID household, int years) {
        long started = System.nanoTime();
        UUID owner =
                memberships.members(household).stream()
                        .filter(m -> m.role() == Role.ADMIN)
                        .map(MembershipRepository.Member::userId)
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new IllegalStateException(
                                                "Demo data needs a household with an admin: "
                                                        + household));
        // TransactionTemplate runs the callback in one database transaction: commit on return,
        // roll back if it throws. (Calling an @Transactional method on this would skip Spring's
        // proxy, so the template is used instead.)
        // Row-level security (ADR 0030) admits only the household on the connection, so the
        // transaction opens inside it. households and household_members have no policy.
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

    private Counts write(UUID owner, UUID household, int years) {
        if (accounts.hasAny(household)) {
            throw new IllegalStateException(
                    "Demo data is only written to a household with no accounts; this household has"
                            + " some.");
        }
        LocalDate today = LocalDate.now(clock.withZone(households.timeZone(household)));
        String currency = households.homeCurrency(household);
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
        tag(household, today, data.transactions(), inserted);

        for (DemoData.Goal g : data.goals()) {
            plan.insertGoal(
                    household, g.name(), g.targetAmount(), g.targetDate(), null, g.afterRank());
        }

        // The paycheck, confirmed: the plan counts on two a month, so a month with three has extra.
        incomeSources.insert(
                household,
                new IncomeSource.Details(
                        "ACME Payroll",
                        IncomeType.SALARY,
                        PaySchedule.BIWEEKLY,
                        DemoPersona.PAYCHECK,
                        null,
                        null,
                        null,
                        ids.get("checking"),
                        owner,
                        MerchantKey.of("ACME PAYROLL", null),
                        true));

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

    /**
     * Three tags across the history: a remodel over the last 14 months, a vacation every July, and
     * tax-deductible bills and pharmacy purchases in every year, the pharmacy ones from a merchant
     * rule. {@code ids} are the rows' ids, in the same order.
     */
    private void tag(UUID household, LocalDate today, List<Transaction> rows, List<UUID> ids) {
        Set<String> homeStores = Set.of("Amazon", "Target", "Costco");
        Set<String> outings =
                Set.of("Chipotle", "Uber Trip", "Lyft", "Starbucks", "DoorDash", "Shell");
        LocalDate remodelFrom = today.minusMonths(14);
        tagRows(
                household,
                "Home remodel",
                "orange",
                rows,
                ids,
                t -> t.date().isAfter(remodelFrom) && homeStores.contains(t.merchant()));
        tagRows(
                household,
                "Vacation",
                "sky",
                rows,
                ids,
                t ->
                        t.date().getMonth() == Month.JULY
                                && t.date().getDayOfMonth() <= 14
                                && outings.contains(t.merchant()));
        UUID taxes =
                tagRows(
                        household,
                        "Tax deductible",
                        "emerald",
                        rows,
                        ids,
                        t -> "Verizon".equals(t.merchant()) || "Xfinity".equals(t.merchant()));
        String pharmacy = MerchantKey.of("CVS Pharmacy", null);
        UUID rule = rules.ensureUserRule(household, pharmacy).id();
        tags.addRuleTags(household, rule, List.of(taxes));
        tags.applyTagRulesForMerchant(household, pharmacy);
    }

    private UUID tagRows(
            UUID household,
            String name,
            String color,
            List<Transaction> rows,
            List<UUID> ids,
            Predicate<Transaction> matches) {
        UUID tag = tags.create(household, name, color);
        List<UUID> tagged = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            // Not every List.of set allows a null lookup, and some rows have no merchant.
            if (rows.get(i).merchant() != null && matches.test(rows.get(i))) {
                tagged.add(ids.get(i));
            }
        }
        tags.bulkUpdateTags(household, tagged, Set.of(tag), Set.of());
        return tag;
    }
}
