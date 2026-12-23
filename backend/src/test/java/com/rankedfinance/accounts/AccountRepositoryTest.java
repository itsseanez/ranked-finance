package com.rankedfinance.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.sync.ConnectionRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    TestcontainersConfiguration.class,
    AccountRepository.class,
    ConnectionRepository.class,
    UserRepository.class
})
class AccountRepositoryTest {

    @Autowired AccountRepository accounts;
    @Autowired ConnectionRepository connections;
    @Autowired JdbcClient jdbc;

    UUID owner;

    @BeforeEach
    void createOwner() {
        owner = TestOwner.create(jdbc);
    }

    private UUID cashAccount() {
        return accounts.insertManual(
                owner,
                new NewManualAccount(
                        "Checking",
                        "Credit Union",
                        null,
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private int snapshotRows(UUID accountId) {
        return jdbc.sql("select count(*) from balance_snapshots where account_id = :id")
                .param("id", accountId)
                .query(Integer.class)
                .single();
    }

    @Test
    void listShowsEachAccountsLatestBalance() {
        UUID id = cashAccount();
        accounts.upsertSnapshot(owner, id, LocalDate.of(2026, 11, 1), new BigDecimal("100.00"));
        accounts.upsertSnapshot(owner, id, LocalDate.of(2026, 11, 20), new BigDecimal("250.50"));

        Account account = accounts.findAll(owner).getFirst();

        assertThat(account.balance()).isEqualByComparingTo("250.50");
        assertThat(account.balanceAsOf()).isEqualTo(LocalDate.of(2026, 11, 20));
        assertThat(account.snapshotCount()).isEqualTo(2);
        assertThat(account.kind()).isEqualTo(AccountKind.CASH);
        assertThat(account.source()).isEqualTo(AccountSource.MANUAL);
        assertThat(accounts.findById(owner, id)).contains(account);
    }

    // Delete only needs to know 0, 1, or more, so the count stops at 2 instead of reading every
    // snapshot of a 10-year history on each list.
    @Test
    void snapshotCountIsCappedAtTwo() {
        UUID id = cashAccount();
        for (int day = 1; day <= 3; day++) {
            accounts.upsertSnapshot(owner, id, LocalDate.of(2026, 11, day), new BigDecimal("1.00"));
        }

        assertThat(accounts.findAll(owner).getFirst().snapshotCount()).isEqualTo(2);
    }

    // The balance reads the newest row of any kind; "as of" and the count read real rows only, so
    // newer filled and derived days never look like an update.
    @Test
    void filledAndDerivedDaysSetTheBalanceButNotAsOfOrTheCount() {
        UUID id = cashAccount();
        UUID onlyFilled = cashAccount();
        accounts.upsertSnapshot(owner, id, LocalDate.of(2026, 11, 1), new BigDecimal("100.00"));
        insertSnapshot(id, LocalDate.of(2026, 11, 2), "150.00", "derived");
        insertSnapshot(id, LocalDate.of(2026, 11, 3), "175.00", "filled");
        insertSnapshot(onlyFilled, LocalDate.of(2026, 11, 3), "50.00", "filled");

        Account account = accounts.findById(owner, id).orElseThrow();
        assertThat(account.balance()).isEqualByComparingTo("175.00");
        assertThat(account.balanceAsOf()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(account.snapshotCount()).isEqualTo(1);

        Account filled = accounts.findById(owner, onlyFilled).orElseThrow();
        assertThat(filled.balance()).isEqualByComparingTo("50.00");
        assertThat(filled.balanceAsOf()).isNull();
        assertThat(filled.snapshotCount()).isZero();
    }

    private void insertSnapshot(UUID accountId, LocalDate date, String balance, String flag) {
        jdbc.sql(
                        "insert into balance_snapshots (account_id, user_id, date, balance, "
                                + flag
                                + ") values (:id, :userId, :date, :balance, true)")
                .param("id", accountId)
                .param("userId", owner)
                .param("date", date)
                .param("balance", new BigDecimal(balance))
                .update();
    }

    @Test
    void sameDaySnapshotOverwrites() {
        UUID id = cashAccount();
        LocalDate day = LocalDate.of(2026, 11, 20);
        accounts.upsertSnapshot(owner, id, day, new BigDecimal("100.00"));
        accounts.upsertSnapshot(owner, id, day, new BigDecimal("300.00"));

        assertThat(snapshotRows(id)).isEqualTo(1);
        assertThat(accounts.findById(owner, id).orElseThrow().balance())
                .isEqualByComparingTo("300.00");
    }

    @Test
    void accountWithNoSnapshotsHasNoBalance() {
        UUID id = cashAccount();

        Account account = accounts.findById(owner, id).orElseThrow();

        assertThat(account.balance()).isNull();
        assertThat(account.balanceAsOf()).isNull();
        assertThat(account.snapshotCount()).isZero();
    }

    private NewManualAccount withMask(String mask) {
        return new NewManualAccount(
                "Card", "Bank", mask, AccountKind.CASH, "USD", null, null, UpdateReminder.MONTHLY);
    }

    @Test
    void letterMaskIsStored() {
        UUID id = accounts.insertManual(owner, withMask("ab12"));

        assertThat(accounts.findById(owner, id).orElseThrow().mask()).isEqualTo("ab12");
    }

    @Test
    void fiveCharacterMaskIsRejected() {
        assertThatThrownBy(() -> accounts.insertManual(owner, withMask("12345")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void deletingAnAccountDeletesItsSnapshots() {
        UUID id = cashAccount();
        accounts.upsertSnapshot(owner, id, LocalDate.of(2026, 11, 1), new BigDecimal("100.00"));

        accounts.delete(owner, id);

        assertThat(accounts.findById(owner, id)).isEmpty();
        assertThat(snapshotRows(id)).isZero();
    }

    @Test
    void updateAndCloseChangeTheAccount() {
        UUID id = cashAccount();

        accounts.update(
                owner,
                id,
                "Savings",
                "Bank",
                "4321",
                new BigDecimal("4.250"),
                new BigDecimal("25.00"),
                UpdateReminder.NEVER,
                true);
        accounts.setClosedOn(owner, id, LocalDate.of(2026, 11, 28));

        Account account = accounts.findById(owner, id).orElseThrow();
        assertThat(account.name()).isEqualTo("Savings");
        assertThat(account.institutionName()).isEqualTo("Bank");
        assertThat(account.mask()).isEqualTo("4321");
        assertThat(account.apr()).isEqualByComparingTo("4.25");
        assertThat(account.minimumPayment()).isEqualByComparingTo("25.00");
        assertThat(account.updateReminder()).isEqualTo(UpdateReminder.NEVER);
        assertThat(account.hidden()).isTrue();
        assertThat(account.closedOn()).isEqualTo(LocalDate.of(2026, 11, 28));

        accounts.setClosedOn(owner, id, null);
        assertThat(accounts.findById(owner, id).orElseThrow().closedOn()).isNull();
    }

    @Test
    void insertSnapshotsWritesEveryDayAndOnlyForTheUsersAccount() {
        UUID id = cashAccount();
        LocalDate day = LocalDate.of(2026, 12, 1);
        accounts.upsertSnapshot(owner, id, day, new BigDecimal("1.00"));

        accounts.insertSnapshots(
                owner,
                id,
                Map.of(day, new BigDecimal("10.00"), day.plusDays(1), new BigDecimal("20.00")));
        accounts.insertSnapshots(UUID.randomUUID(), id, Map.of(day.plusDays(2), BigDecimal.ONE));

        assertThat(snapshotRows(id)).isEqualTo(2);
        assertThat(accounts.findById(owner, id).orElseThrow().balance())
                .isEqualByComparingTo("20.00");
        assertThat(
                        jdbc.sql(
                                        "select balance from balance_snapshots"
                                                + " where account_id = :id and date = :date")
                                .param("id", id)
                                .param("date", day)
                                .query(BigDecimal.class)
                                .single())
                .isEqualByComparingTo("10.00");
    }

    @Test
    void anotherUsersAccountIsInvisible() {
        UUID id = cashAccount();

        assertThat(accounts.findById(UUID.randomUUID(), id)).isEmpty();
        assertThat(accounts.findAll(UUID.randomUUID())).isEmpty();
    }

    private UUID linkedAccount(AccountKind kind, BigDecimal apr, UUID duplicateOf) {
        UUID connectionId =
                connections.insert(
                        owner,
                        "plaid",
                        UUID.randomUUID().toString(),
                        "ins_1",
                        "Bank",
                        new byte[] {1});
        return accounts.insertLinked(
                owner,
                new NewLinkedAccount(
                        connectionId,
                        "acc-" + UUID.randomUUID(),
                        "Linked",
                        "Bank",
                        "1234",
                        "depository",
                        "checking",
                        kind,
                        true,
                        "USD",
                        apr,
                        null,
                        null,
                        null,
                        null,
                        duplicateOf));
    }

    private int countedAccounts() {
        return jdbc.sql("select count(*) from counted_accounts where user_id = :u")
                .param("u", owner)
                .query(Integer.class)
                .single();
    }

    @Test
    void possibleDuplicateIsLeftOutOfCountedAccounts() {
        UUID manual = cashAccount();
        UUID linked = linkedAccount(AccountKind.CASH, null, manual);

        assertThat(countedAccounts()).isEqualTo(1);
        Account shown = accounts.findById(owner, linked).orElseThrow();
        assertThat(shown.possibleDuplicateOf()).isEqualTo(manual);
        assertThat(shown.possibleDuplicateName()).isEqualTo("Checking");
        assertThat(shown.connectionStatus()).isEqualTo("active");
    }

    @Test
    void clearingThePossibleDuplicateCountsIt() {
        UUID manual = cashAccount();
        UUID linked = linkedAccount(AccountKind.CASH, null, manual);

        accounts.setPossibleDuplicateOf(owner, linked, null);

        assertThat(countedAccounts()).isEqualTo(2);
        assertThat(accounts.findById(owner, linked).orElseThrow().possibleDuplicateOf()).isNull();
    }

    @Test
    void convertToManualKeepsTheBalanceAndHistory() {
        UUID linked = linkedAccount(AccountKind.CASH, null, null);
        accounts.upsertSnapshot(owner, linked, LocalDate.of(2026, 11, 1), new BigDecimal("5.00"));
        accounts.upsertSnapshot(owner, linked, LocalDate.of(2026, 11, 2), new BigDecimal("7.00"));
        accounts.closeByProvider(owner, linked, LocalDate.of(2026, 11, 3));
        Account closed = accounts.findById(owner, linked).orElseThrow();
        assertThat(closed.closedByProvider()).isTrue();
        assertThat(closed.closedOn()).isEqualTo(LocalDate.of(2026, 11, 3));

        accounts.convertToManual(owner, linked);

        Account manual = accounts.findById(owner, linked).orElseThrow();
        assertThat(manual.source()).isEqualTo(AccountSource.MANUAL);
        assertThat(manual.connectionId()).isNull();
        assertThat(manual.providerAccountId()).isNull();
        assertThat(manual.closedOn()).isNull();
        assertThat(manual.closedByProvider()).isFalse();
        assertThat(manual.updateReminder()).isEqualTo(UpdateReminder.MONTHLY);
        assertThat(manual.balance()).isEqualByComparingTo("7.00");
        assertThat(manual.snapshotCount()).isEqualTo(2);
    }

    // Otherwise the converted account would stay out of counted_accounts with no question left to
    // answer.
    @Test
    void convertToManualClearsThePossibleDuplicate() {
        UUID manual = cashAccount();
        UUID linked = linkedAccount(AccountKind.CASH, null, manual);

        accounts.convertToManual(owner, linked);

        assertThat(accounts.findById(owner, linked).orElseThrow().possibleDuplicateOf()).isNull();
        assertThat(countedAccounts()).isEqualTo(2);
    }

    // Ruling R2: a linked debt account may have no APR, and still converts to manual.
    @Test
    void convertToManualWorksOnALinkedDebtAccountWithNoApr() {
        UUID linked = linkedAccount(AccountKind.DEBT, null, null);

        accounts.convertToManual(owner, linked);

        Account manual = accounts.findById(owner, linked).orElseThrow();
        assertThat(manual.source()).isEqualTo(AccountSource.MANUAL);
        assertThat(manual.apr()).isNull();
    }

    @Test
    void reopenAndOwnerKindAndLinkedUpdate() {
        UUID linked = linkedAccount(AccountKind.CASH, null, null);
        accounts.closeByProvider(owner, linked, LocalDate.of(2026, 11, 3));
        accounts.reopenByProvider(owner, linked);
        Account reopened = accounts.findById(owner, linked).orElseThrow();
        assertThat(reopened.closedOn()).isNull();
        assertThat(reopened.closedByProvider()).isFalse();

        accounts.setKindByOwner(owner, linked, AccountKind.INVESTMENT);
        accounts.updateLinked(
                owner,
                linked,
                new LinkedAccountUpdate(
                        "9876", "depository", "savings", null, null, null, null, null, null, null));

        Account a = accounts.findById(owner, linked).orElseThrow();
        assertThat(a.kind()).isEqualTo(AccountKind.INVESTMENT);
        assertThat(a.kindSetByOwner()).isTrue();
        assertThat(a.kindConfirmed()).isTrue();
        assertThat(a.mask()).isEqualTo("9876");
        assertThat(accounts.findByConnection(owner, a.connectionId())).hasSize(1);
        assertThat(accounts.findByProviderAccount(owner, a.connectionId(), a.providerAccountId()))
                .isPresent();
    }

    @Test
    void connectionFlagsSkipRemovedConnections() {
        UUID linked = linkedAccount(AccountKind.CASH, null, null);
        UUID connectionId = accounts.findById(owner, linked).orElseThrow().connectionId();
        connections.setDisconnectAt(owner, connectionId, java.time.Instant.now().plusSeconds(3600));
        connections.setNewAccountsAvailable(owner, connectionId, true);

        assertThat(accounts.connectionFlags(owner))
                .containsExactly(new ConnectionFlags("active", true, true));

        connections.setStatus(owner, connectionId, "removed");
        assertThat(accounts.connectionFlags(owner)).isEmpty();
    }

    @Test
    void aLinkedRetirementAccountTakesItsTaxTreatmentFromTheSubtype() {
        assertThat(taxTreatmentOf(linkedWith("investment", "roth 401k", AccountKind.RETIREMENT)))
                .isEqualTo("roth");
        assertThat(taxTreatmentOf(linkedWith("investment", "401k", AccountKind.RETIREMENT)))
                .isEqualTo("pre_tax");
        assertThat(taxTreatmentOf(linkedWith("investment", "brokerage", AccountKind.INVESTMENT)))
                .isNull();
        assertThat(taxTreatmentOf(linkedWith("investment", "retirement", AccountKind.RETIREMENT)))
                .isNull();
    }

    @Test
    void aSyncDoesNotOverwriteTheUsersChoice() {
        UUID id = linkedWith("investment", "401k", AccountKind.RETIREMENT);
        accounts.setTaxTreatment(owner, id, "roth");

        accounts.updateLinked(
                owner,
                id,
                new LinkedAccountUpdate(
                        "1234",
                        "investment",
                        "401k",
                        AccountKind.RETIREMENT,
                        true,
                        null,
                        null,
                        null,
                        null,
                        null));

        assertThat(taxTreatmentOf(id)).isEqualTo("roth");
        assertThat(accounts.findById(owner, id).orElseThrow().taxTreatment()).isEqualTo("roth");
    }

    @Test
    void leavingRetirementClearsTheTaxTreatment() {
        UUID id = linkedWith("investment", "roth", AccountKind.RETIREMENT);

        accounts.setKindByOwner(owner, id, AccountKind.INVESTMENT);

        assertThat(taxTreatmentOf(id)).isNull();
    }

    private String taxTreatmentOf(UUID id) {
        return jdbc.sql("select tax_treatment from accounts where id = :id")
                .param("id", id)
                .query(String.class)
                .optional()
                .orElse(null);
    }

    private String debtTypeOf(UUID id) {
        return jdbc.sql("select debt_type from accounts where id = :id")
                .param("id", id)
                .query(String.class)
                .optional()
                .orElse(null);
    }

    private UUID linkedWith(String rawType, String rawSubtype, AccountKind kind) {
        UUID connectionId =
                connections.insert(
                        owner,
                        "plaid",
                        UUID.randomUUID().toString(),
                        "ins_1",
                        "Bank",
                        new byte[] {1});
        return accounts.insertLinked(
                owner,
                new NewLinkedAccount(
                        connectionId,
                        "acc-" + UUID.randomUUID(),
                        "Linked",
                        "Bank",
                        "1234",
                        rawType,
                        rawSubtype,
                        kind,
                        true,
                        "USD",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null));
    }

    @Test
    void linkedCreditAccountBecomesACard() {
        UUID id = linkedWith("credit", "credit card", AccountKind.DEBT);

        assertThat(debtTypeOf(id)).isEqualTo("card");
    }

    @Test
    void linkedMortgageSubtypeBecomesAMortgage() {
        UUID id = linkedWith("loan", "mortgage", AccountKind.DEBT);

        assertThat(debtTypeOf(id)).isEqualTo("mortgage");
    }

    @Test
    void aLinkedAccountThatIsNotDebtHasNoDebtType() {
        UUID id = linkedWith("depository", "checking", AccountKind.CASH);

        assertThat(debtTypeOf(id)).isNull();
    }

    @Test
    void anOwnerKindChangeKeepsTheFactsConsistent() {
        UUID id = linkedWith("depository", "checking", AccountKind.CASH);
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", id)
                .update();

        accounts.setKindByOwner(owner, id, AccountKind.DEBT);
        assertThat(debtTypeOf(id)).isEqualTo("other");
        assertThat(
                        jdbc.sql("select emergency_fund from accounts where id = :id")
                                .param("id", id)
                                .query(Boolean.class)
                                .single())
                .isFalse();

        accounts.setKindByOwner(owner, id, AccountKind.INVESTMENT);
        assertThat(debtTypeOf(id)).isNull();
    }

    @Test
    void kindChangeClearsPrimaryResidence() {
        UUID home = accounts.insertManual(owner, manual("Home", AccountKind.PROPERTY));
        accounts.setPrimaryResidence(owner, home, true);

        accounts.setKindByOwner(owner, home, AccountKind.OTHER_ASSET);

        assertThat(
                        jdbc.sql("select primary_residence from accounts where id = :id")
                                .param("id", home)
                                .query(Boolean.class)
                                .single())
                .isFalse();
    }

    // The V16 backfill runs against rows written before the "a debt has a type" check existed. The
    // real table has that check now (and the app's role can't drop it), so the test copies the
    // table's columns without its checks into a temporary table, writes such rows there, and runs
    // the statements between the markers in the migration file itself against the copy. The
    // temporary table goes away when the test's transaction rolls back.
    @Test
    void aLoanLinkedToAHomeIsAMortgage() throws Exception {
        jdbc.sql("create temporary table legacy_accounts (like accounts including defaults)")
                .update();
        UUID homeLoan = legacyAccount("debt", null, null, null);
        UUID card = legacyAccount("debt", "credit", "credit card", null);
        UUID equity = legacyAccount("debt", "loan", "home equity", null);
        UUID auto = legacyAccount("debt", "loan", "auto", null);
        UUID student = legacyAccount("debt", "loan", "student", null);
        UUID unknown = legacyAccount("debt", "loan", "personal", null);
        UUID handEntered = legacyAccount("debt", null, null, null);
        UUID carLinkedToHome = legacyAccount("debt", "loan", "auto", null);
        UUID home = legacyAccount("property", null, null, homeLoan);
        legacyAccount("property", null, null, carLinkedToHome);

        String migration =
                new String(
                        getClass()
                                .getResourceAsStream("/db/migration/V16__rank_facts.sql")
                                .readAllBytes(),
                        java.nio.charset.StandardCharsets.UTF_8);
        String backfill =
                migration.substring(
                        migration.indexOf("-- backfill:start"),
                        migration.indexOf("-- backfill:end"));
        for (String statement : backfill.split(";")) {
            String sql =
                    statement
                            .replaceAll("(?m)^--.*$", "")
                            .replaceAll("\\baccounts\\b", "legacy_accounts")
                            .strip();
            if (!sql.isEmpty()) {
                jdbc.sql(sql).update();
            }
        }

        assertThat(legacyDebtType(homeLoan)).isEqualTo("mortgage");
        assertThat(legacyDebtType(carLinkedToHome)).isEqualTo("mortgage");
        assertThat(legacyDebtType(card)).isEqualTo("card");
        assertThat(legacyDebtType(equity)).isEqualTo("mortgage");
        assertThat(legacyDebtType(auto)).isEqualTo("auto");
        assertThat(legacyDebtType(student)).isEqualTo("student");
        assertThat(legacyDebtType(unknown)).isEqualTo("other");
        assertThat(legacyDebtType(handEntered)).isEqualTo("other");
        assertThat(legacyDebtType(home)).isNull();
    }

    // The V28 backfill gives accounts linked before V27 the tax treatment their subtype implies.
    // Same approach as the V16 test: run the statements between the markers on a constraint-free
    // copy of the table.
    @Test
    void aRothAccountLinkedBeforeTheColumnExistedIsBackfilled() throws Exception {
        jdbc.sql("create temporary table legacy_accounts (like accounts including defaults)")
                .update();
        UUID roth = legacyAccount("retirement", "investment", "roth 401k", null);
        UUID k401 = legacyAccount("retirement", "investment", "401k", null);
        UUID unknown = legacyAccount("retirement", "investment", "retirement", null);
        UUID handEntered = legacyAccount("retirement", null, null, null);
        UUID ownerChose = legacyAccount("retirement", "investment", "roth", null);
        jdbc.sql("update legacy_accounts set tax_treatment = 'pre_tax' where id = :id")
                .param("id", ownerChose)
                .update();
        UUID brokerage = legacyAccount("investment", "investment", "roth", null);

        String migration =
                new String(
                        getClass()
                                .getResourceAsStream(
                                        "/db/migration/V28__backfill_tax_treatment.sql")
                                .readAllBytes(),
                        java.nio.charset.StandardCharsets.UTF_8);
        String backfill =
                migration.substring(
                        migration.indexOf("-- backfill:start"),
                        migration.indexOf("-- backfill:end"));
        for (String statement : backfill.split(";")) {
            String sql =
                    statement
                            .replaceAll("(?m)^--.*$", "")
                            .replaceAll("\\baccounts\\b", "legacy_accounts")
                            .strip();
            if (!sql.isEmpty()) {
                jdbc.sql(sql).update();
            }
        }

        assertThat(legacyColumn("tax_treatment", roth)).isEqualTo("roth");
        assertThat(legacyColumn("tax_treatment", k401)).isEqualTo("pre_tax");
        assertThat(legacyColumn("tax_treatment", unknown)).isNull();
        assertThat(legacyColumn("tax_treatment", handEntered)).isNull();
        assertThat(legacyColumn("tax_treatment", ownerChose)).isEqualTo("pre_tax");
        assertThat(legacyColumn("tax_treatment", brokerage)).isNull();
    }

    private String legacyColumn(String column, UUID id) {
        // The column name comes from this test, never from input.
        return jdbc.sql("select " + column + " from legacy_accounts where id = :id")
                .param("id", id)
                .query(String.class)
                .optional()
                .orElse(null);
    }

    private String legacyDebtType(UUID id) {
        return jdbc.sql("select debt_type from legacy_accounts where id = :id")
                .param("id", id)
                .query(String.class)
                .optional()
                .orElse(null);
    }

    private UUID legacyAccount(String kind, String rawType, String rawSubtype, UUID linkedLoan) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into legacy_accounts (id, user_id, household_id, owner_user_id, source,
                                                     name, kind, currency, update_reminder, raw_type,
                                                     raw_subtype, linked_loan_id)
                        values (:id, :userId, :householdId, :userId, 'manual', 'Legacy', :kind, 'USD',
                                'monthly', :rawType, :rawSubtype, :linkedLoan)
                        """)
                .param("id", id)
                .param("userId", owner)
                .param("householdId", TestOwner.householdOf(jdbc, owner))
                .param("kind", kind)
                .param("rawType", rawType)
                .param("rawSubtype", rawSubtype)
                .param("linkedLoan", linkedLoan)
                .update();
        return id;
    }

    private static NewManualAccount manual(String name, AccountKind kind) {
        return new NewManualAccount(
                name, null, null, kind, "USD", null, null, UpdateReminder.MONTHLY);
    }

    @Test
    void paysInFullOnACashAccountIsRejectedByTheDatabase() {
        UUID id = cashAccount();

        assertThatThrownBy(
                        () ->
                                jdbc.sql("update accounts set pays_in_full = true where id = :id")
                                        .param("id", id)
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void linkingALoanToAHomeMakesItAMortgageAndClearsPaysInFull() {
        UUID home = accounts.insertManual(owner, manual("Home", AccountKind.PROPERTY));
        UUID card =
                accounts.insertManual(
                        owner,
                        new NewManualAccount(
                                "Loan",
                                null,
                                null,
                                AccountKind.DEBT,
                                "USD",
                                new BigDecimal("5.000"),
                                null,
                                UpdateReminder.MONTHLY,
                                DebtType.CARD));
        accounts.setFacts(owner, card, DebtType.CARD, true, false, null);

        accounts.setLinkedLoan(owner, home, card);

        assertThat(debtTypeOf(card)).isEqualTo("mortgage");
        assertThat(accounts.findById(owner, card).orElseThrow().paysInFull()).isFalse();
    }

    @Test
    void findPropertyLinkedToReturnsOnlyTheUsersProperty() {
        UUID home = accounts.insertManual(owner, manual("Home", AccountKind.PROPERTY));
        UUID loan = debtAccount(owner, "Loan");
        UUID other = debtAccount(owner, "Other loan");
        accounts.setLinkedLoan(owner, home, loan);

        assertThat(accounts.findPropertyLinkedTo(owner, loan, null).orElseThrow().id())
                .isEqualTo(home);
        assertThat(accounts.findPropertyLinkedTo(owner, loan, home)).isEmpty();
        assertThat(accounts.findPropertyLinkedTo(owner, other, null)).isEmpty();
        assertThat(accounts.findPropertyLinkedTo(UUID.randomUUID(), loan, null)).isEmpty();
    }

    @Test
    void findPropertyLinkedToToleratesSeveralAndSkipsClosed() {
        UUID a = accounts.insertManual(owner, manual("A", AccountKind.PROPERTY));
        UUID b = accounts.insertManual(owner, manual("B", AccountKind.PROPERTY));
        UUID loan = debtAccount(owner, "Loan");
        accounts.setLinkedLoan(owner, a, loan);
        accounts.setLinkedLoan(owner, b, loan);

        assertThat(accounts.findPropertyLinkedTo(owner, loan, null)).isPresent();
        assertThat(accounts.findPropertyLinkedTo(owner, loan, a).orElseThrow().id()).isEqualTo(b);

        accounts.setClosedOn(owner, b, java.time.LocalDate.of(2026, 1, 1));
        assertThat(accounts.findPropertyLinkedTo(owner, loan, a)).isEmpty();
    }

    private void transaction(UUID userId, UUID accountId, LocalDate date) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, user_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description)
                        values (:id, :u, :a, :p, :date, -1.00, 'USD', false, 'x')
                        """)
                .param("id", id)
                .param("u", userId)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .update();
    }

    @Test
    void transactionMonthsListsEachMonthOnce() {
        UUID id = cashAccount();
        UUID other = cashAccount();
        transaction(owner, id, LocalDate.of(2026, 10, 31));
        transaction(owner, id, LocalDate.of(2026, 11, 1));
        transaction(owner, id, LocalDate.of(2026, 11, 30));
        transaction(owner, other, LocalDate.of(2026, 9, 15));

        assertThat(accounts.transactionMonths(owner, id))
                .containsExactlyInAnyOrder(YearMonth.of(2026, 10), YearMonth.of(2026, 11));
        assertThat(accounts.transactionMonths(owner, cashAccount())).isEmpty();
        UUID stranger = UUID.randomUUID();
        assertThat(accounts.transactionMonths(stranger, id)).isEmpty();
    }

    @Test
    void aTombstoneIsPerConnectionAndUser() {
        UUID connectionId =
                connections.insert(owner, "plaid", "item-t", "ins_1", "Bank", new byte[] {1});
        UUID otherConnection =
                connections.insert(owner, "plaid", "item-u", "ins_1", "Bank", new byte[] {1});

        assertThat(accounts.isTombstoned(owner, connectionId, "acc-1")).isFalse();
        accounts.tombstone(owner, connectionId, "acc-1");
        accounts.tombstone(owner, connectionId, "acc-1");

        assertThat(accounts.isTombstoned(owner, connectionId, "acc-1")).isTrue();
        assertThat(accounts.isTombstoned(owner, connectionId, "acc-2")).isFalse();
        assertThat(accounts.isTombstoned(owner, otherConnection, "acc-1")).isFalse();
        UUID stranger = UUID.randomUUID();
        assertThat(accounts.isTombstoned(stranger, connectionId, "acc-1")).isFalse();
    }

    @Test
    void lockingAConnectionFindsOnlyTheOwnersRow() {
        UUID connectionId =
                connections.insert(owner, "plaid", "item-l", "ins_1", "Bank", new byte[] {1});

        assertThat(accounts.lockConnection(owner, connectionId)).isTrue();
        UUID stranger = UUID.randomUUID();
        assertThat(accounts.lockConnection(stranger, connectionId)).isFalse();
    }

    private UUID debtAccount(UUID userId, String name) {
        return accounts.insertManual(
                userId,
                new NewManualAccount(
                        name,
                        null,
                        null,
                        AccountKind.DEBT,
                        "USD",
                        new BigDecimal("5.000"),
                        null,
                        UpdateReminder.MONTHLY,
                        DebtType.MORTGAGE));
    }
}
