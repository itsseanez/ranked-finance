package com.rankedfinance.sync;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.categories.CategorizationService;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.categories.CategoryRuleRepository;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.categories.StarterData;
import com.rankedfinance.categories.TransactionsChangedListener;
import com.rankedfinance.categories.TransferService;
import com.rankedfinance.categories.TransferSuggestionRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The syncer opens and commits its own transactions, so these tests run outside a test transaction
 * (NOT_SUPPORTED) and empty the tables after each test instead of rolling back.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@RecordApplicationEvents
@Import({
    com.rankedfinance.common.HouseholdWriteLock.class,
    TestcontainersConfiguration.class,
    ConnectionSyncerTest.Config.class,
    ConnectionSyncer.class,
    ConnectionRepository.class,
    TransactionRepository.class,
    AccountRepository.class,
    com.rankedfinance.accounts.AccountService.class,
    com.rankedfinance.accounts.AccountMerge.class,
    com.rankedfinance.accounts.AccountMove.class,
    com.rankedfinance.accounts.AccountInUse.class,
    com.rankedfinance.common.HouseholdSwitch.class,
    com.rankedfinance.categories.AccountDeletedListener.class,
    UserRepository.class,
    CategorizationService.class,
    MonthlyTotalsRepository.class,
    TransactionsChangedListener.class,
    TransferService.class,
    TransferSuggestionRepository.class,
    CategoryRepository.class,
    CategoryRuleRepository.class,
    com.rankedfinance.categories.TagRepository.class,
    StarterData.class,
    com.rankedfinance.user.HouseholdRepository.class,
    com.rankedfinance.user.MembershipRepository.class
})
class ConnectionSyncerTest {

    /** 11:30 PM on Dec 5 in Los Angeles. */
    static final Instant NOW = Instant.parse("2026-12-06T07:30:00Z");

    static final LocalDate OWNER_TODAY = LocalDate.of(2026, 12, 5);
    static final String SECRET = "access-sandbox-not-a-real-token";

    @TestConfiguration
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

        @Bean
        FakeDataProvider fakeDataProvider() {
            return new FakeDataProvider();
        }

        @Bean
        TokenCipher tokenCipher() {
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            return new AesGcmTokenCipher(
                    new EncryptionProperties(Base64.getEncoder().encodeToString(key), 1));
        }
    }

    @Autowired ConnectionSyncer syncer;
    @Autowired FakeDataProvider fake;
    @Autowired TokenCipher cipher;
    @Autowired ConnectionRepository connections;
    @Autowired AccountRepository accounts;
    @Autowired com.rankedfinance.accounts.AccountService accountService;
    @Autowired TransactionRepository transactions;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;
    @Autowired CategoryRepository categories;
    @Autowired StarterData starterData;
    @Autowired ApplicationEvents events;
    @Autowired com.rankedfinance.common.HouseholdWriteLock writeLock;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;

    UUID owner;
    UUID household;
    UUID connection;

    @BeforeEach
    void setUp() {
        starterData.load();
        fake.reset();
        owner = TestOwner.create(jdbc);
        TestOwner.setTimeZone(jdbc, owner, "America/Los_Angeles");
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        connection =
                connections.insert(
                        household,
                        owner,
                        "plaid",
                        "item-1",
                        "ins_1",
                        "Test Bank",
                        cipher.encrypt(SECRET));
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    static ProviderAccount checking(String balance) {
        return account("acc-1", "Plaid Checking", AccountKind.CASH, true, "USD", balance);
    }

    static ProviderAccount account(
            String id,
            String name,
            AccountKind kind,
            boolean kindConfirmed,
            String currency,
            String balance) {
        return new ProviderAccount(
                id,
                name,
                "depository",
                "checking",
                kind,
                kindConfirmed,
                "0000",
                currency,
                new BigDecimal(balance),
                null,
                null,
                null,
                null,
                null);
    }

    static ProviderTransaction tx(String id, String accountId, boolean pending, String replaces) {
        return new ProviderTransaction(
                id,
                accountId,
                LocalDate.of(2026, 12, 4),
                null,
                new BigDecimal("-12.34"),
                "USD",
                pending,
                replaces,
                "Coffee",
                "Cafe",
                "FOOD_AND_DRINK/COFFEE",
                null);
    }

    static ProviderTransaction tx(String id, LocalDate date, boolean pending, String replaces) {
        ProviderTransaction t = tx(id, "acc-1", pending, replaces);
        return new ProviderTransaction(
                t.providerTransactionId(),
                t.providerAccountId(),
                date,
                t.authorizedDate(),
                t.amount(),
                t.currency(),
                t.pending(),
                t.replacesPendingId(),
                t.description(),
                t.merchant(),
                t.providerCategory(),
                null);
    }

    static TransactionBatch added(String cursor, ProviderTransaction... added) {
        return new TransactionBatch(List.of(added), List.of(), List.of(), cursor);
    }

    private Account onlyAccount() {
        List<Account> all = accounts.findByConnection(household, owner, connection);
        assertThat(all).hasSize(1);
        return all.getFirst();
    }

    private List<StoredTransaction> storedTransactions() {
        return transactions.findByAccount(household, onlyAccount().id());
    }

    private int count(String table) {
        // Every counted table is household data.
        return jdbc.sql("select count(*) from " + table + " where household_id = :h")
                .param("h", household)
                .query(Integer.class)
                .single();
    }

    private Connection reload() {
        return connections.findById(household, connection).orElseThrow();
    }

    // A new linked account is shared, so it may only ask "same as …?" about a shared account:
    // pointing at the linker's private one would show it to everyone and drop the shared account
    // from the household's totals.
    @Test
    void aNewLinkedAccountIsNeverADuplicateOfAPrivateAccount() {
        accounts.insertManual(
                household,
                owner,
                new com.rankedfinance.accounts.NewManualAccount(
                        "My checking",
                        "Test Bank",
                        null,
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        com.rankedfinance.accounts.UpdateReminder.MONTHLY,
                        null,
                        "private"));
        fake.accounts = List.of(checking("110.00"));

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        assertThat(onlyAccount().possibleDuplicateOf()).isNull();
    }

    @Test
    void aNewLinkedAccountMayBeADuplicateOfASharedAccount() {
        UUID manual =
                accounts.insertManual(
                        household,
                        owner,
                        new com.rankedfinance.accounts.NewManualAccount(
                                "My checking",
                                "Test Bank",
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                com.rankedfinance.accounts.UpdateReminder.MONTHLY));
        fake.accounts = List.of(checking("110.00"));

        syncer.sync(household, connection);

        assertThat(onlyAccount().possibleDuplicateOf()).isEqualTo(manual);
    }

    @Test
    void aMovedAccountKeepsSyncingInItsNewHousehold() {
        fake.accounts = List.of(checking("110.00"), savings("500.00"));
        fake.batch = added("c1", tx("t-1", "acc-1", false, null));
        syncer.sync(household, connection);
        UUID moved =
                accounts.findByProviderAccount(household, connection, "acc-1").orElseThrow().id();
        // The owner moves the checking account to a second household they belong to; the
        // connection stays here, where it was linked.
        UUID bob = TestOwner.createPerson(jdbc, "bob@example.com", "Bob");
        UUID other = TestOwner.householdOf(jdbc, bob);
        new com.rankedfinance.user.MembershipRepository(jdbc)
                .add(other, owner, com.rankedfinance.user.Role.MEMBER);
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(s -> accounts.move(moved, other));

        fake.accounts = List.of(checking("120.00"), savings("510.00"));
        fake.batch =
                new TransactionBatch(
                        List.of(tx("t-2", "acc-1", false, null), tx("t-3", "acc-2", false, null)),
                        List.of(tx("t-1", "acc-1", false, null)),
                        List.of(),
                        "c2");
        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        // No second checking account appears here, and the savings account syncs as before.
        assertThat(accounts.findOnConnectionForJob(household, connection))
                .extracting(Account::providerAccountId)
                .containsExactly("acc-2");
        UUID savingsId =
                accounts.findByProviderAccount(household, connection, "acc-2").orElseThrow().id();
        assertThat(transactions.findByAccount(household, savingsId)).hasSize(1);
        // The moved account gets its balance and new transactions in its new household, under that
        // household's row-level security, and is categorized there.
        TestHousehold.run(
                other,
                () -> {
                    Account account = accounts.findForJob(other, moved).orElseThrow();
                    assertThat(account.balance()).isEqualByComparingTo("120.00");
                    assertThat(transactions.findByAccount(other, moved))
                            .extracting(StoredTransaction::providerTransactionId)
                            .containsExactlyInAnyOrder("t-1", "t-2");
                    assertThat(
                                    jdbc.sql(
                                                    "select count(*) from transactions"
                                                            + " where account_id = :a"
                                                            + " and category_id is null")
                                            .param("a", moved)
                                            .query(Integer.class)
                                            .single())
                            .isZero();
                });
        assertThat(events.stream(TransactionsChanged.class).map(TransactionsChanged::householdId))
                .contains(household, other);
    }

    // A bank whose linker left its household (keeping the bank: its accounts moved with them)
    // brings no new accounts into that household; the moved account keeps syncing where it is.
    @Test
    void aLinkerWhoLeftBringsInNoNewAccounts() {
        fake.accounts = List.of(checking("110.00"));
        syncer.sync(household, connection);
        UUID moved =
                accounts.findByProviderAccount(household, connection, "acc-1").orElseThrow().id();
        UUID bob = TestOwner.createPerson(jdbc, "bob@example.com", "Bob");
        UUID other = TestOwner.householdOf(jdbc, bob);
        com.rankedfinance.user.MembershipRepository memberships =
                new com.rankedfinance.user.MembershipRepository(jdbc);
        memberships.add(other, owner, com.rankedfinance.user.Role.MEMBER);
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(s -> accounts.move(moved, other));
        memberships.remove(household, owner);

        fake.accounts = List.of(checking("120.00"), savings("510.00"));
        fake.batch = added("c1", tx("t-1", "acc-1", false, null), tx("t-2", "acc-2", false, null));
        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        assertThat(accounts.findOnConnectionForJob(household, connection)).isEmpty();
        assertThat(
                        jdbc.sql("select count(*) from transactions where household_id = :h")
                                .param("h", household)
                                .query(Integer.class)
                                .single())
                .isZero();
        TestHousehold.run(
                other,
                () -> {
                    assertThat(accounts.findForJob(other, moved).orElseThrow().balance())
                            .isEqualByComparingTo("120.00");
                    assertThat(transactions.findByAccount(other, moved))
                            .extracting(StoredTransaction::providerTransactionId)
                            .containsExactly("t-1");
                });
    }

    // A linker demoted to guest is treated like one who left: a guest adds nothing to a
    // household, so their bank brings no new accounts into it.
    @Test
    void aDemotedGuestsBankAddsNoNewAccounts() {
        fake.accounts = List.of(checking("110.00"));
        syncer.sync(household, connection);
        UUID moved =
                accounts.findByProviderAccount(household, connection, "acc-1").orElseThrow().id();
        UUID bob = TestOwner.createPerson(jdbc, "bob@example.com", "Bob");
        UUID other = TestOwner.householdOf(jdbc, bob);
        com.rankedfinance.user.MembershipRepository memberships =
                new com.rankedfinance.user.MembershipRepository(jdbc);
        memberships.add(other, owner, com.rankedfinance.user.Role.ADMIN);
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(s -> accounts.move(moved, other));
        memberships.add(household, bob, com.rankedfinance.user.Role.ADMIN);
        memberships.setRole(household, owner, com.rankedfinance.user.Role.GUEST);

        fake.accounts = List.of(checking("120.00"), savings("510.00"));
        fake.batch = added("c1", tx("t-1", "acc-1", false, null), tx("t-2", "acc-2", false, null));
        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        assertThat(accounts.findOnConnectionForJob(household, connection)).isEmpty();
        assertThat(
                        jdbc.sql("select count(*) from transactions where household_id = :h")
                                .param("h", household)
                                .query(Integer.class)
                                .single())
                .isZero();
    }

    @Test
    void aMovedAccountDeletedInItsNewHouseholdStaysDeleted() {
        fake.accounts = List.of(checking("110.00"));
        syncer.sync(household, connection);
        UUID moved = onlyAccount().id();
        UUID bob = TestOwner.createPerson(jdbc, "bob@example.com", "Bob");
        UUID other = TestOwner.householdOf(jdbc, bob);
        new com.rankedfinance.user.MembershipRepository(jdbc)
                .add(other, owner, com.rankedfinance.user.Role.MEMBER);
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(s -> accounts.move(moved, other));

        // Deleted from its new household: the tombstone goes where a sync of the connection
        // looks, in the connection's household, so the bank's next sync doesn't bring it back.
        TestHousehold.run(other, () -> accountService.delete(other, owner, moved));
        syncer.sync(household, connection);

        assertThat(accounts.findOnConnectionForJob(household, connection)).isEmpty();
        assertThat(accounts.isTombstoned(household, connection, "acc-1")).isTrue();
    }

    static ProviderAccount savings(String balance) {
        return account("acc-2", "Plaid Saving", AccountKind.CASH, true, "USD", balance);
    }

    @Test
    void balanceIsDatedTodayInTheOwnersZone() {
        fake.accounts = List.of(checking("110.00"));

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        Account account = onlyAccount();
        assertThat(account.balanceAsOf()).isEqualTo(OWNER_TODAY);
        assertThat(account.balance()).isEqualByComparingTo("110.00");
        assertThat(account.institutionName()).isEqualTo("Test Bank");
        assertThat(fake.secretsSeen).containsExactly(SECRET);
    }

    @Test
    void secondSyncTheSameDayOverwritesTodaysSnapshot() {
        fake.accounts = List.of(checking("110.00"));
        syncer.sync(household, connection);
        fake.accounts = List.of(checking("120.00"));

        syncer.sync(household, connection);

        assertThat(count("balance_snapshots")).isEqualTo(1);
        assertThat(onlyAccount().balance()).isEqualByComparingTo("120.00");
    }

    @Test
    void postedTransactionReplacesPending() {
        fake.accounts = List.of(checking("110.00"));
        fake.batch = added("c1", tx("pending-1", "acc-1", true, null));
        syncer.sync(household, connection);
        fake.batch = added("c2", tx("posted-1", "acc-1", false, "pending-1"));

        syncer.sync(household, connection);

        assertThat(storedTransactions())
                .singleElement()
                .satisfies(
                        t -> {
                            assertThat(t.providerTransactionId()).isEqualTo("posted-1");
                            assertThat(t.pending()).isFalse();
                        });
    }

    @Test
    void postedRowKeepsTheCategoryYouSetOnItsPendingRow() {
        fake.accounts = List.of(checking("110.00"));
        fake.batch = added("c1", tx("pending-1", "acc-1", true, null));
        syncer.sync(household, connection);
        UUID groceries = categories.findByKey("food.groceries").orElseThrow().id();
        jdbc.sql(
                        """
                        update transactions set category_id = :c, category_source = 'user'
                        where household_id = :u and provider_transaction_id = 'pending-1'
                        """)
                .param("c", groceries)
                .param("u", household)
                .update();
        fake.batch = added("c2", tx("posted-1", "acc-1", false, "pending-1"));

        syncer.sync(household, connection);

        assertThat(
                        jdbc.sql(
                                        """
                                        select provider_transaction_id, category_id,
                                               category_source
                                        from transactions where household_id = :u
                                        """)
                                .param("u", household)
                                .query()
                                .listOfRows())
                .singleElement()
                .satisfies(
                        row -> {
                            assertThat(row.get("provider_transaction_id")).isEqualTo("posted-1");
                            assertThat(row.get("category_id")).isEqualTo(groceries);
                            assertThat(row.get("category_source")).isEqualTo("user");
                        });
    }

    @Test
    void postedRowKeepsThePendingRowsTagsAndRemovals() {
        fake.accounts = List.of(checking("110.00"));
        fake.batch = added("c1", tx("pending-1", "acc-1", true, null));
        syncer.sync(household, connection);
        jdbc.sql(
                        """
                        with added as (
                          insert into tags (id, household_id, name, color)
                          values (gen_random_uuid(), :h, 'Kept', 'sky'),
                                 (gen_random_uuid(), :h, 'Taken off', 'rose')
                          returning id, name),
                        applied as (
                          insert into transaction_tags (transaction_id, tag_id, household_id, source)
                          select t.id, g.id, :h, 'user' from transactions t, added g
                          where t.household_id = :h and g.name = 'Kept')
                        insert into transaction_tag_removals (transaction_id, tag_id, household_id)
                        select t.id, g.id, :h from transactions t, added g
                        where t.household_id = :h and g.name = 'Taken off'
                        """)
                .param("h", household)
                .update();
        fake.batch =
                new TransactionBatch(
                        List.of(tx("posted-1", "acc-1", false, "pending-1")),
                        List.of(),
                        List.of("pending-1"),
                        "c2");

        syncer.sync(household, connection);

        for (var expected :
                java.util.Map.of(
                                "transaction_tags", "Kept",
                                "transaction_tag_removals", "Taken off")
                        .entrySet()) {
            assertThat(
                            jdbc.sql(
                                            "select t.provider_transaction_id || ' ' || g.name from "
                                                    + expected.getKey()
                                                    + " x join tags g on g.id = x.tag_id"
                                                    + " join transactions t on t.id = x.transaction_id")
                                    .query(String.class)
                                    .list())
                    .containsExactly("posted-1 " + expected.getValue());
        }
    }

    @Test
    void postedRowKeepsTheCategoryWhenPlaidAlsoRemovesThePendingId() {
        fake.accounts = List.of(checking("110.00"));
        fake.batch = added("c1", tx("pending-1", "acc-1", true, null));
        syncer.sync(household, connection);
        UUID groceries = categories.findByKey("food.groceries").orElseThrow().id();
        jdbc.sql(
                        """
                        update transactions set category_id = :c, category_source = 'user'
                        where household_id = :u and provider_transaction_id = 'pending-1'
                        """)
                .param("c", groceries)
                .param("u", household)
                .update();
        // What /transactions/sync really sends: the pending id in removed, the posted row added.
        fake.batch =
                new TransactionBatch(
                        List.of(tx("posted-1", "acc-1", false, "pending-1")),
                        List.of(),
                        List.of("pending-1"),
                        "c2");

        syncer.sync(household, connection);

        assertThat(
                        jdbc.sql(
                                        """
                                        select provider_transaction_id, category_id,
                                               category_source
                                        from transactions where household_id = :u
                                        """)
                                .param("u", household)
                                .query()
                                .listOfRows())
                .singleElement()
                .satisfies(
                        row -> {
                            assertThat(row.get("provider_transaction_id")).isEqualTo("posted-1");
                            assertThat(row.get("category_id")).isEqualTo(groceries);
                            assertThat(row.get("category_source")).isEqualTo("user");
                        });
    }

    @Test
    void changeEventNamesTheSavedRowsAndEveryMonthTouched() {
        fake.accounts = List.of(checking("110.00"));
        fake.batch =
                added(
                        "c1",
                        tx("gone", LocalDate.of(2026, 9, 15), false, null),
                        tx("pending-1", LocalDate.of(2026, 10, 31), true, null),
                        tx("moved", LocalDate.of(2026, 11, 30), false, null));
        syncer.sync(household, connection);
        events.clear();
        fake.batch =
                new TransactionBatch(
                        List.of(tx("posted-1", LocalDate.of(2026, 12, 2), false, "pending-1")),
                        List.of(tx("moved", LocalDate.of(2026, 12, 1), false, null)),
                        List.of("gone"),
                        "c2");

        syncer.sync(household, connection);

        List<UUID> saved =
                jdbc.sql(
                                """
                                select id from transactions
                                where household_id = :u and provider_transaction_id in ('posted-1', 'moved')
                                """)
                        .param("u", household)
                        .query(UUID.class)
                        .list();
        assertThat(events.stream(TransactionsChanged.class))
                .singleElement()
                .satisfies(
                        e -> {
                            assertThat(e.householdId()).isEqualTo(household);
                            assertThat(e.transactionIds())
                                    .containsExactlyInAnyOrderElementsOf(saved);
                            assertThat(e.months())
                                    .containsExactlyInAnyOrder(
                                            YearMonth.of(2026, 9),
                                            YearMonth.of(2026, 10),
                                            YearMonth.of(2026, 11),
                                            YearMonth.of(2026, 12));
                        });
    }

    @Test
    void syncedRowsAreCategorizedBeforeCommit() {
        fake.accounts = List.of(checking("110.00"));
        fake.batch = added("c1", tx("t-1", "acc-1", false, null));

        syncer.sync(household, connection);

        assertThat(
                        jdbc.sql(
                                        """
                                        select count(*) from transactions
                                        where household_id = :u and category_id is not null
                                        """)
                                .param("u", household)
                                .query(Integer.class)
                                .single())
                .isEqualTo(1);
    }

    @Test
    void aMatchingOutflowAndInflowProduceAnOpenSuggestion() {
        fake.accounts =
                List.of(
                        account("acc-1", "Checking", AccountKind.CASH, true, "USD", "500.00"),
                        account("acc-2", "Savings", AccountKind.CASH, true, "USD", "500.00"));
        LocalDate day = LocalDate.of(2026, 12, 4);
        fake.batch =
                added(
                        "c1",
                        new ProviderTransaction(
                                "t-out",
                                "acc-1",
                                day,
                                null,
                                new BigDecimal("-500.00"),
                                "USD",
                                false,
                                null,
                                "Move",
                                null,
                                null,
                                null),
                        new ProviderTransaction(
                                "t-in",
                                "acc-2",
                                day,
                                null,
                                new BigDecimal("500.00"),
                                "USD",
                                false,
                                null,
                                "Move",
                                null,
                                null,
                                null));

        syncer.sync(household, connection);

        assertThat(count("transfer_suggestions")).isEqualTo(1);
    }

    @Test
    void monthlyTotalsAreRecomputedWithTheSync() {
        fake.accounts = List.of(checking("110.00"));
        ProviderTransaction t = tx("t-1", "acc-1", false, null);
        fake.batch = added("c1", t);

        syncer.sync(household, connection);

        assertThat(
                        jdbc.sql(
                                        """
                                        select c.key || '=' || m.amount from monthly_totals m
                                        join categories c on c.id = m.category_id
                                        where m.household_id = :u
                                        """)
                                .param("u", household)
                                .query(String.class)
                                .list())
                .containsExactly("food.restaurants=-12.34");
    }

    // Plaid can send a transaction with neither currency code; it is in its account's currency.
    @Test
    void transactionWithoutACurrencyUsesItsAccountsCurrency() {
        fake.accounts = List.of(checking("110.00"));
        ProviderTransaction t = tx("t-1", "acc-1", false, null);
        fake.batch =
                added(
                        "c1",
                        new ProviderTransaction(
                                t.providerTransactionId(),
                                t.providerAccountId(),
                                t.date(),
                                t.authorizedDate(),
                                t.amount(),
                                null,
                                t.pending(),
                                t.replacesPendingId(),
                                t.description(),
                                t.merchant(),
                                t.providerCategory(),
                                null));

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        assertThat(
                        jdbc.sql("select currency from transactions where household_id = :u")
                                .param("u", household)
                                .query(String.class)
                                .list())
                .containsExactly("USD");
    }

    @Test
    void removedTransactionsAreDeleted() {
        fake.accounts = List.of(checking("110.00"));
        fake.batch = added("c1", tx("t-1", "acc-1", false, null), tx("t-2", "acc-1", false, null));
        syncer.sync(household, connection);
        fake.batch = new TransactionBatch(List.of(), List.of(), List.of("t-1"), "c2");

        syncer.sync(household, connection);

        assertThat(storedTransactions())
                .extracting(StoredTransaction::providerTransactionId)
                .containsExactly("t-2");
    }

    @Test
    void replayedBatchIsHarmless() {
        fake.accounts = List.of(checking("110.00"));
        fake.batch =
                new TransactionBatch(
                        List.of(tx("t-1", "acc-1", false, null)),
                        List.of(tx("t-2", "acc-1", false, "pending-9")),
                        List.of("t-gone"),
                        "c1");

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);
        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        assertThat(storedTransactions())
                .extracting(StoredTransaction::providerTransactionId)
                .containsExactlyInAnyOrder("t-1", "t-2");
        assertThat(count("balance_snapshots")).isEqualTo(1);
    }

    @Test
    void failedRunChangesNothing() {
        Instant earlier = Instant.parse("2026-12-01T00:00:00Z");
        connections.saveSyncResult(household, connection, "c0", earlier);
        connections.setStatus(household, connection, "needs_reconnect");
        fake.accounts = List.of(checking("110.00"));
        fake.batch = added("c1", tx("t-1", "acc-1", false, null));
        fake.syncFailure = new ProviderException(ProviderException.Kind.UNAVAILABLE);

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.UNAVAILABLE);

        assertThat(fake.listAccountsCalls).hasValue(1);
        assertThat(accounts.findByConnection(household, owner, connection)).isEmpty();
        assertThat(count("balance_snapshots")).isZero();
        assertThat(count("transactions")).isZero();
        Connection after = reload();
        assertThat(after.syncCursor()).isEqualTo("c0");
        assertThat(after.status()).isEqualTo("needs_reconnect");
        assertThat(after.lastSuccessfulUpdate()).isEqualTo(earlier);
    }

    @Test
    void loginRequiredMarksNeedsReconnect() {
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.LOGIN_REQUIRED);

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.LOGIN_REQUIRED);

        assertThat(reload().status()).isEqualTo("needs_reconnect");
    }

    @Test
    void revokedMarksRevoked() {
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.REVOKED);
        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.REVOKED);
        assertThat(reload().status()).isEqualTo("revoked");

        // A connection the provider no longer knows can't be repaired either.
        connections.setStatus(household, connection, "active");
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.NOT_FOUND);
        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.REVOKED);
        assertThat(reload().status()).isEqualTo("revoked");
    }

    @Test
    void unavailableLeavesTheStatusAlone() {
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.UNAVAILABLE);
        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.UNAVAILABLE);
        assertThat(reload().status()).isEqualTo("active");

        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.FAILED);
        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.FAILED);
        assertThat(reload().status()).isEqualTo("active");
    }

    @Test
    void successClearsNeedsReconnectButKeepsTheDisconnectDate() {
        connections.setStatus(household, connection, "needs_reconnect");
        connections.setDisconnectAt(household, connection, Instant.parse("2026-12-20T00:00:00Z"));
        fake.batch = FakeDataProvider.emptyBatch("c1");

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        Connection after = reload();
        assertThat(after.status()).isEqualTo("active");
        assertThat(after.disconnectAt()).isEqualTo(Instant.parse("2026-12-20T00:00:00Z"));
        assertThat(after.syncCursor()).isEqualTo("c1");
        assertThat(after.lastSuccessfulUpdate()).isEqualTo(fake.lastSuccessfulUpdate);
    }

    @Test
    void unknownUpdateTimeKeepsThePreviousOne() {
        Instant earlier = Instant.parse("2026-12-01T00:00:00Z");
        connections.saveSyncResult(household, connection, "c0", earlier);
        fake.lastSuccessfulUpdate = null;

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        assertThat(reload().lastSuccessfulUpdate()).isEqualTo(earlier);
    }

    @Test
    void ownerNameAndKindSurviveASync() {
        fake.accounts =
                List.of(
                        account(
                                "acc-1",
                                "Plaid Brokerage",
                                AccountKind.INVESTMENT,
                                false,
                                "USD",
                                "500.00"));
        syncer.sync(household, connection);
        Account first = onlyAccount();
        accounts.update(
                household,
                first.id(),
                "My Brokerage",
                first.institutionName(),
                first.mask(),
                first.apr(),
                first.minimumPayment(),
                first.updateReminder(),
                first.hidden());
        accounts.setKindByOwner(household, first.id(), AccountKind.RETIREMENT);

        syncer.sync(household, connection);

        Account after = onlyAccount();
        assertThat(after.name()).isEqualTo("My Brokerage");
        assertThat(after.kind()).isEqualTo(AccountKind.RETIREMENT);
        assertThat(after.kindConfirmed()).isTrue();
    }

    private static ProviderTransaction withLogo(ProviderTransaction t, String url) {
        return new ProviderTransaction(
                t.providerTransactionId(),
                t.providerAccountId(),
                t.date(),
                t.authorizedDate(),
                t.amount(),
                t.currency(),
                t.pending(),
                t.replacesPendingId(),
                t.description(),
                t.merchant(),
                t.providerCategory(),
                url);
    }

    @Test
    void offersLogosForSavedRows() {
        fake.accounts =
                List.of(
                        checking("110.00"),
                        account("acc-cad", "Loonie", AccountKind.CASH, true, "CAD", "50.00"));
        fake.batch =
                added(
                        "c1",
                        withLogo(tx("t-1", "acc-1", false, null), "https://logo.example/cafe.png"),
                        withLogo(tx("t-2", "acc-cad", false, null), "https://logo.example/x.png"),
                        tx("t-3", "acc-1", false, null));

        syncer.sync(household, connection);

        assertThat(events.stream(MerchantLogosOffered.class))
                .singleElement()
                .satisfies(
                        e -> {
                            assertThat(e.householdId()).isEqualTo(household);
                            assertThat(e.logos())
                                    .containsExactly(
                                            new MerchantLogosOffered.OfferedLogo(
                                                    "Cafe",
                                                    "Coffee",
                                                    "https://logo.example/cafe.png"));
                        });
    }

    @Test
    void noLogosNoEvent() {
        fake.accounts = List.of(checking("110.00"));
        fake.batch = added("c1", tx("t-1", "acc-1", false, null));

        syncer.sync(household, connection);

        assertThat(events.stream(MerchantLogosOffered.class)).isEmpty();
    }

    @Test
    void transactionsForASkippedAccountAreIgnored() {
        fake.accounts =
                List.of(
                        checking("110.00"),
                        account("acc-cad", "Loonie", AccountKind.CASH, true, "CAD", "50.00"));
        fake.batch =
                added("c1", tx("t-1", "acc-1", false, null), tx("t-2", "acc-cad", false, null));

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        assertThat(onlyAccount().providerAccountId()).isEqualTo("acc-1");
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void importAccountsReportsTheSkippedAccounts() {
        fake.accounts =
                List.of(
                        checking("110.00"),
                        account("acc-cad", "Loonie", AccountKind.CASH, true, "CAD", "50.00"));

        assertThat(syncer.importAccounts(household, connection))
                .isEqualTo(
                        new ImportResult(
                                SyncOutcome.SYNCED, List.of(new SkippedAccount("Loonie", "CAD"))));
    }

    @Test
    void missingAccountIsClosedAndReturningOneReopened() {
        fake.accounts = List.of(checking("110.00"));
        syncer.sync(household, connection);
        fake.accounts = List.of();

        syncer.sync(household, connection);
        Account closed = onlyAccount();
        assertThat(closed.closedOn()).isEqualTo(OWNER_TODAY);
        assertThat(closed.closedByProvider()).isTrue();

        fake.accounts = List.of(checking("115.00"));
        syncer.sync(household, connection);
        Account reopened = onlyAccount();
        assertThat(reopened.closedOn()).isNull();
        assertThat(reopened.closedByProvider()).isFalse();
        assertThat(reopened.balance()).isEqualByComparingTo("115.00");
    }

    @Test
    void removedOrMissingConnectionIsNotSynced() {
        connections.setStatus(household, connection, "removed");

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.REMOVED);
        assertThat(syncer.sync(household, UUID.randomUUID())).isEqualTo(SyncOutcome.REMOVED);
        assertThat(syncer.importAccounts(household, connection).outcome())
                .isEqualTo(SyncOutcome.REMOVED);
        assertThat(fake.listAccountsCalls).hasValue(0);
    }

    @Test
    void importAccountsLeavesTransactionsForTheFullSync() {
        fake.accounts = List.of(checking("110.00"));
        fake.batch = added("c1", tx("t-1", "acc-1", false, null));

        assertThat(syncer.importAccounts(household, connection))
                .isEqualTo(new ImportResult(SyncOutcome.SYNCED, List.of()));

        assertThat(onlyAccount().balance()).isEqualByComparingTo("110.00");
        assertThat(fake.cursorsSeen).isEmpty();
        assertThat(count("transactions")).isZero();
        assertThat(reload().syncCursor()).isNull();
    }

    @Test
    void secondSyncWaitsForTheFirst() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        fake.blockFirstListAccounts(entered, release);
        fake.accounts = List.of(checking("110.00"));
        fake.batch = FakeDataProvider.emptyBatch("c1");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<SyncOutcome> first =
                    pool.submit(
                            () ->
                                    TestHousehold.call(
                                            household, () -> syncer.sync(household, connection)));
            assertThat(entered.await(10, SECONDS)).isTrue();

            Future<SyncOutcome> second =
                    pool.submit(
                            () ->
                                    TestHousehold.call(
                                            household, () -> syncer.sync(household, connection)));
            // The first sync holds the row lock, so the second waits before calling the provider.
            assertThatThrownBy(() -> second.get(500, MILLISECONDS))
                    .isInstanceOf(TimeoutException.class);
            assertThat(fake.listAccountsCalls).hasValue(1);

            release.countDown();
            assertThat(first.get(10, SECONDS)).isEqualTo(SyncOutcome.SYNCED);
            assertThat(second.get(10, SECONDS)).isEqualTo(SyncOutcome.SYNCED);
            assertThat(fake.cursorsSeen).containsExactly(null, "c1");
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void theHouseholdLockIsFreeWhileTheSyncWaitsOnTheProvider() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        fake.blockSyncTransactions(entered, release);
        fake.accounts = List.of(checking("110.00"));
        fake.batch = added("c1", tx("t-1", "acc-1", false, null));
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<SyncOutcome> sync =
                    pool.submit(
                            () ->
                                    TestHousehold.call(
                                            household, () -> syncer.sync(household, connection)));
            assertThat(entered.await(10, SECONDS)).isTrue();

            // A Review write for the same user gets the lock at once (within 200 ms) while the
            // sync is still fetching, so a slow provider never holds up the owner's changes.
            new TransactionTemplate(transactionManager)
                    .executeWithoutResult(
                            s -> {
                                jdbc.sql("set local lock_timeout = '200ms'").update();
                                writeLock.lock(household);
                            });

            release.countDown();
            assertThat(sync.get(10, SECONDS)).isEqualTo(SyncOutcome.SYNCED);
            assertThat(count("transactions")).isEqualTo(1);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void syncSkipsATombstonedAccount() {
        ProviderAccount savings =
                account("acc-2", "Plaid Saving", AccountKind.CASH, true, "USD", "500.00");
        fake.accounts = List.of(checking("110.00"), savings);
        accounts.tombstone(household, connection, "acc-2");
        // The provider still lists the deleted account and its transactions.
        fake.batch = added("c1", tx("t-1", "acc-1", false, null), tx("t-2", "acc-2", false, null));

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        assertThat(onlyAccount().providerAccountId()).isEqualTo("acc-1");
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(count("balance_snapshots")).isEqualTo(1);
        assertThat(storedTransactions())
                .extracting(StoredTransaction::providerTransactionId)
                .containsExactly("t-1");
    }

    @Test
    void deleteWaitsForARunningSync() throws Exception {
        fake.accounts = List.of(checking("110.00"));
        fake.batch = added("c1", tx("t-1", "acc-1", false, null));
        syncer.sync(household, connection);
        UUID deleted = onlyAccount().id();

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        fake.blockSyncTransactions(entered, release);
        fake.batch = added("c2", tx("t-2", "acc-1", false, null));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<SyncOutcome> sync =
                    pool.submit(
                            () ->
                                    TestHousehold.call(
                                            household, () -> syncer.sync(household, connection)));
            assertThat(entered.await(10, SECONDS)).isTrue();

            // The account page's delete takes the same connection lock, so it waits for the sync.
            Future<?> delete =
                    pool.submit(
                            () ->
                                    TestHousehold.run(
                                            household,
                                            () ->
                                                    accountService.delete(
                                                            household, owner, deleted)));
            assertThatThrownBy(() -> delete.get(500, MILLISECONDS))
                    .isInstanceOf(TimeoutException.class);

            release.countDown();
            assertThat(sync.get(10, SECONDS)).isEqualTo(SyncOutcome.SYNCED);
            delete.get(10, SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        assertThat(accounts.findByConnection(household, owner, connection)).isEmpty();
        assertThat(count("transactions")).isZero();

        // The provider still lists it, but the next sync doesn't bring it back.
        fake.blockSyncTransactions(null, null);
        fake.batch = added("c3", tx("t-3", "acc-1", false, null));
        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);
        assertThat(accounts.findByConnection(household, owner, connection)).isEmpty();
        assertThat(count("transactions")).isZero();
        assertThat(count("balance_snapshots")).isZero();
    }

    @Test
    void deletingTheLastAccountKeepsTheConnectionAndKeepsSkippingIt() {
        fake.accounts = List.of(checking("110.00"));
        fake.batch = added("c1", tx("t-1", "acc-1", false, null));
        syncer.sync(household, connection);

        accountService.delete(household, owner, onlyAccount().id());

        assertThat(reload().status()).isEqualTo("active");
        fake.batch = added("c2", tx("t-2", "acc-1", false, null));
        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);
        assertThat(syncer.importAccounts(household, connection).outcome())
                .isEqualTo(SyncOutcome.SYNCED);
        assertThat(accounts.findByConnection(household, owner, connection)).isEmpty();
        assertThat(count("transactions")).isZero();
        assertThat(reload().status()).isEqualTo("active");
    }

    // --- Households (Task 7) ---

    /** Makes the person a member of a second household and switches them to it. */
    private UUID switchToAnotherHousehold(UUID person) {
        UUID other = new com.rankedfinance.user.HouseholdRepository(jdbc).create("Other", "USD");
        new com.rankedfinance.user.MembershipRepository(jdbc)
                .add(other, person, com.rankedfinance.user.Role.ADMIN);
        users.setCurrentHousehold(person, other);
        return other;
    }

    private int categorizedRowsIn(UUID household) {
        return jdbc.sql(
                        """
                        select count(*) from transactions
                        where household_id = :h and category_id is not null
                        """)
                .param("h", household)
                .query(Integer.class)
                .single();
    }

    @Test
    void aSyncForOneHouseholdCategorizesItsRowsWhileTheLinkerWorksInAnother() {
        UUID other = switchToAnotherHousehold(owner);
        fake.accounts = List.of(checking("110.00"));
        fake.batch = added("c1", tx("t-1", "acc-1", false, null));

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        assertThat(categorizedRowsIn(household)).isEqualTo(1);
        assertThat(categorizedRowsIn(other)).isZero();
        assertThat(
                        jdbc.sql("select count(*) from monthly_totals where household_id = :h")
                                .param("h", household)
                                .query(Integer.class)
                                .single())
                .isPositive();
    }

    @Test
    void syncedAccountsTakeTheLinkersOwnershipAndChosenVisibility() {
        UUID member = TestOwner.addMember(jdbc, household, "m@example.com", "Mo");
        jdbc.sql(
                        """
                        update connections set linked_by_user_id = :m,
                                               default_visibility = 'private'
                        where id = :c
                        """)
                .param("m", member)
                .param("c", connection)
                .update();
        fake.accounts = List.of(checking("110.00"));

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        var row =
                jdbc.sql(
                                """
                                select household_id, owner_user_id, visibility from accounts
                                where connection_id = :c
                                """)
                        .param("c", connection)
                        .query()
                        .singleRow();
        assertThat(row.get("household_id")).isEqualTo(household);
        assertThat(row.get("owner_user_id")).isEqualTo(member);
        assertThat(row.get("visibility")).isEqualTo("private");
    }

    @Test
    void aRemovedLinkersConnectionKeepsSyncing() {
        UUID member = TestOwner.addMember(jdbc, household, "m@example.com", "Mo");
        jdbc.sql("update connections set linked_by_user_id = :m where id = :c")
                .param("m", member)
                .param("c", connection)
                .update();
        fake.accounts = List.of(checking("110.00"));
        syncer.sync(household, connection);
        // The linker leaves: no membership and no household of their own.
        new com.rankedfinance.user.MembershipRepository(jdbc).remove(household, member);
        users.setCurrentHousehold(member, null);
        fake.batch = added("c1", tx("t-1", "acc-1", false, null));

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        assertThat(categorizedRowsIn(household)).isEqualTo(1);
        assertThat(onlyAccount().balance()).isEqualByComparingTo("110.00");
    }

    // Sync finds a connection's accounts by household and connection, not by who owns or sees
    // them, so a linked account merged into another person's account (which they then made
    // Sync finds a connection's accounts by household and connection, not by who owns or sees
    // them, so a linked account merged into another person's account keeps syncing into it,
    // even after it is made private, rather than coming back as a new account.
    @Test
    void aMergedAccountKeepsSyncingWhoeverOwnsItAndWhateverItsVisibility() {
        UUID member = TestOwner.addMember(jdbc, household, "m@example.com", "Mo");
        fake.accounts = List.of(checking("110.00"));
        syncer.sync(household, connection);
        UUID linked = onlyAccount().id();
        UUID manual =
                accounts.insertManual(
                        household,
                        member,
                        new com.rankedfinance.accounts.NewManualAccount(
                                "Checking",
                                "Test Bank",
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                com.rankedfinance.accounts.UpdateReminder.MONTHLY));
        accountService.sameAs(
                household, member, linked, new com.rankedfinance.accounts.SameAsRequest(manual));
        jdbc.sql("update accounts set visibility = 'private' where id = :id")
                .param("id", manual)
                .update();
        fake.accounts = List.of(checking("120.00"));
        fake.batch = added("c1", tx("t-1", "acc-1", false, null));

        assertThat(syncer.sync(household, connection)).isEqualTo(SyncOutcome.SYNCED);

        assertThat(
                        jdbc.sql("select id from accounts where connection_id = :c")
                                .param("c", connection)
                                .query(UUID.class)
                                .list())
                .containsExactly(manual);
        assertThat(
                        jdbc.sql("select account_id from transactions where household_id = :h")
                                .param("h", household)
                                .query(UUID.class)
                                .list())
                .containsExactly(manual);
    }
}
