package com.rankedfinance.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.sync.ConnectionRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    com.rankedfinance.common.HouseholdWriteLock.class,
    TestcontainersConfiguration.class,
    AccountMerge.class,
    AccountRepository.class,
    ConnectionRepository.class,
    UserRepository.class
})
class AccountMergeTest {

    @Autowired AccountMerge merge;
    @Autowired AccountRepository accounts;
    @Autowired ConnectionRepository connections;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;
    UUID connectionId;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        connectionId =
                connections.insert(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        "plaid",
                        "item-1",
                        "ins_1",
                        "Bank",
                        new byte[] {1});
    }

    private UUID manual(AccountKind kind, BigDecimal apr) {
        return accounts.insertManual(
                household,
                owner,
                new NewManualAccount(
                        "My Card",
                        "Hand Typed",
                        null,
                        kind,
                        "USD",
                        apr,
                        null,
                        UpdateReminder.NEVER));
    }

    private UUID linked(AccountKind kind, BigDecimal apr) {
        return accounts.insertLinked(
                household,
                owner,
                new NewLinkedAccount(
                        connectionId,
                        "acc-1",
                        "Plaid Card",
                        "Bank",
                        "1234",
                        "credit",
                        "credit card",
                        kind,
                        true,
                        "USD",
                        apr,
                        new BigDecimal("35.00"),
                        null,
                        null,
                        null,
                        null));
    }

    private int count(String sql, UUID id) {
        return jdbc.sql(sql).param("id", id).query(Integer.class).single();
    }

    @Test
    void mergeKeepsTheManualAccountsIdAndHistory() {
        UUID manual = manual(AccountKind.CASH, null);
        accounts.upsertSnapshot(
                household, manual, LocalDate.of(2026, 11, 1), new BigDecimal("10.00"));
        accounts.upsertSnapshot(
                household, manual, LocalDate.of(2026, 11, 20), new BigDecimal("20.00"));
        UUID linked = linked(AccountKind.CASH, null);
        accounts.upsertSnapshot(
                household, linked, LocalDate.of(2026, 12, 5), new BigDecimal("30.00"));

        merge.mergeLinkedIntoManual(household, linked, manual);

        assertThat(count("select count(*) from balance_snapshots where account_id = :id", manual))
                .isEqualTo(3);
        Account merged = accounts.findById(household, owner, manual).orElseThrow();
        assertThat(merged.source()).isEqualTo(AccountSource.PROVIDER);
        assertThat(merged.name()).isEqualTo("My Card");
        assertThat(merged.connectionId()).isEqualTo(connectionId);
        assertThat(merged.providerAccountId()).isEqualTo("acc-1");
        assertThat(merged.mask()).isEqualTo("1234");
        assertThat(merged.possibleDuplicateOf()).isNull();
        assertThat(accounts.findById(household, owner, linked)).isEmpty();
    }

    // The merged account takes the bank's owner, but it is still the account Sam typed in.
    @Test
    void mergeKeepsTheManualAccountsAddedBy() {
        UUID sam = TestOwner.addMember(jdbc, household, "sam@example.com", "Sam");
        UUID manual =
                accounts.insertManual(
                        household,
                        sam,
                        new NewManualAccount(
                                "Sam's Card",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.NEVER));
        UUID linked = linked(AccountKind.CASH, null);

        merge.mergeLinkedIntoManual(household, linked, manual);

        Account merged = accounts.findById(household, owner, manual).orElseThrow();
        assertThat(merged.ownerUserId()).isEqualTo(owner);
        assertThat(merged.addedByUserId()).isEqualTo(sam);
        assertThat(merged.addedByName()).isEqualTo("Sam");
    }

    @Test
    void linkedBalanceWinsOnTheSameDay() {
        UUID manual = manual(AccountKind.CASH, null);
        LocalDate day = LocalDate.of(2026, 12, 5);
        accounts.upsertSnapshot(household, manual, day, new BigDecimal("10.00"));
        UUID linked = linked(AccountKind.CASH, null);
        accounts.upsertSnapshot(household, linked, day, new BigDecimal("99.00"));

        merge.mergeLinkedIntoManual(household, linked, manual);

        assertThat(count("select count(*) from balance_snapshots where account_id = :id", manual))
                .isEqualTo(1);
        assertThat(accounts.findById(household, owner, manual).orElseThrow().balance())
                .isEqualByComparingTo("99.00");
    }

    @Test
    void aDerivedLinkedRowNeverReplacesARealManualRow() {
        UUID manual = manual(AccountKind.CASH, null);
        LocalDate day = LocalDate.of(2026, 12, 5);
        accounts.upsertSnapshot(household, manual, day, new BigDecimal("10.00"));
        UUID linked = linked(AccountKind.CASH, null);
        jdbc.sql(
                        """
                        insert into balance_snapshots (account_id, household_id, date, balance, derived)
                        values (:id, (select household_id from accounts where id = :id), :date, 99.00, true)
                        """)
                .param("id", linked)
                .param("date", day)
                .update();

        merge.mergeLinkedIntoManual(household, linked, manual);

        assertThat(
                        jdbc.sql(
                                        "select balance from balance_snapshots where account_id = :id and date = :date and not derived")
                                .param("id", manual)
                                .param("date", day)
                                .query(BigDecimal.class)
                                .single())
                .isEqualByComparingTo("10.00");
    }

    // A filled row only repeats the manual balance; the linked account's worked-back day knows
    // more.
    @Test
    void aDerivedLinkedRowReplacesAFilledManualRow() {
        UUID manual = manual(AccountKind.CASH, null);
        LocalDate day = LocalDate.of(2026, 12, 5);
        accounts.upsertSnapshot(household, manual, day.minusDays(3), new BigDecimal("10.00"));
        insertRow(manual, day, "10.00", false, true);
        UUID linked = linked(AccountKind.CASH, null);
        insertRow(linked, day, "99.00", true, false);

        merge.mergeLinkedIntoManual(household, linked, manual);

        assertThat(
                        jdbc.sql(
                                        "select balance from balance_snapshots where account_id = :id"
                                                + " and date = :date and derived and not filled")
                                .param("id", manual)
                                .param("date", day)
                                .query(BigDecimal.class)
                                .single())
                .isEqualByComparingTo("99.00");
    }

    private void insertRow(
            UUID id, LocalDate day, String balance, boolean derived, boolean filled) {
        jdbc.sql(
                        """
                        insert into balance_snapshots (account_id, household_id, date, balance, derived, filled)
                        values (:id, (select household_id from accounts where id = :id), :date, :balance, :derived, :filled)
                        """)
                .param("id", id)
                .param("date", day)
                .param("balance", new BigDecimal(balance))
                .param("derived", derived)
                .param("filled", filled)
                .update();
    }

    @Test
    void transactionsMoveToTheManualAccount() {
        UUID manual = manual(AccountKind.CASH, null);
        UUID linked = linked(AccountKind.CASH, null);
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                                                  date, amount, currency, pending, description)
                        values (:tid, (select household_id from accounts where id = :accountId), :accountId, 't1', '2026-12-01', 5.00, 'USD', false, 'x')
                        """)
                .param("tid", UUID.randomUUID())
                .param("accountId", linked)
                .update();

        merge.mergeLinkedIntoManual(household, linked, manual);

        assertThat(count("select count(*) from transactions where account_id = :id", manual))
                .isEqualTo(1);
    }

    @Test
    void typedAprIsKeptWhenTheLinkedAccountHasNone() {
        UUID manual = manual(AccountKind.DEBT, new BigDecimal("19.990"));
        UUID linked = linked(AccountKind.DEBT, null);

        merge.mergeLinkedIntoManual(household, linked, manual);

        Account merged = accounts.findById(household, owner, manual).orElseThrow();
        assertThat(merged.apr()).isEqualByComparingTo("19.99");
        assertThat(merged.minimumPayment()).isEqualByComparingTo("35.00");
    }

    @Test
    void linkedAprReplacesTheTypedOne() {
        UUID manual = manual(AccountKind.DEBT, new BigDecimal("19.990"));
        UUID linked = linked(AccountKind.DEBT, new BigDecimal("24.500"));

        merge.mergeLinkedIntoManual(household, linked, manual);

        assertThat(accounts.findById(household, owner, manual).orElseThrow().apr())
                .isEqualByComparingTo("24.50");
    }

    // A manual account with no last 4 matches every linked account of its kind at that bank. Once
    // one of them is merged in, the account is linked, so the other questions could only fail.
    @Test
    void mergeClearsTheOtherQuestionsAboutTheSameManualAccount() {
        UUID manual = manual(AccountKind.CASH, null);
        UUID linked = linked(AccountKind.CASH, null);
        UUID otherLinked =
                accounts.insertLinked(
                        household,
                        owner,
                        new NewLinkedAccount(
                                connectionId,
                                "acc-2",
                                "Plaid Savings",
                                "Bank",
                                "5678",
                                "depository",
                                "savings",
                                AccountKind.CASH,
                                true,
                                "USD",
                                null,
                                null,
                                null,
                                null,
                                null,
                                manual));
        accounts.setPossibleDuplicateOf(household, linked, manual);

        merge.mergeLinkedIntoManual(household, linked, manual);

        assertThat(
                        accounts.findById(household, owner, otherLinked)
                                .orElseThrow()
                                .possibleDuplicateOf())
                .isNull();
    }

    @Test
    void selfMergeIsRejectedAndKeepsTheAccount() {
        UUID linked = linked(AccountKind.CASH, null);
        accounts.upsertSnapshot(
                household, linked, LocalDate.of(2026, 12, 5), new BigDecimal("30.00"));

        assertThatThrownBy(() -> merge.mergeLinkedIntoManual(household, linked, linked))
                .isInstanceOf(ApiException.class);

        assertThat(accounts.findById(household, owner, linked)).isPresent();
        assertThat(count("select count(*) from balance_snapshots where account_id = :id", linked))
                .isEqualTo(1);
    }

    @Test
    void anAccountInAnotherCurrencyIsRejected() {
        UUID linked = linked(AccountKind.CASH, null);
        UUID cad =
                accounts.insertManual(
                        household,
                        owner,
                        new NewManualAccount(
                                "Loonie Checking",
                                "Hand Typed",
                                null,
                                AccountKind.CASH,
                                "CAD",
                                null,
                                null,
                                UpdateReminder.NEVER));

        assertThatThrownBy(() -> merge.mergeLinkedIntoManual(household, linked, cad))
                .isInstanceOf(ApiException.class);

        assertThat(accounts.findById(household, owner, linked)).isPresent();
        assertThat(accounts.findById(household, owner, cad).orElseThrow().source())
                .isEqualTo(AccountSource.MANUAL);
    }

    @Test
    void aProviderAccountAsTheTargetIsRejected() {
        UUID linked = linked(AccountKind.CASH, null);
        UUID otherConnection =
                connections.insert(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        "plaid",
                        "item-2",
                        "ins_2",
                        "Bank 2",
                        new byte[] {1});
        UUID target =
                accounts.insertLinked(
                        household,
                        owner,
                        new NewLinkedAccount(
                                otherConnection,
                                "acc-2",
                                "Other",
                                "Bank 2",
                                "9999",
                                "depository",
                                "checking",
                                AccountKind.CASH,
                                true,
                                "USD",
                                null,
                                null,
                                null,
                                null,
                                null,
                                null));

        assertThatThrownBy(() -> merge.mergeLinkedIntoManual(household, linked, target))
                .isInstanceOf(ApiException.class);

        assertThat(accounts.findById(household, owner, target).orElseThrow().providerAccountId())
                .isEqualTo("acc-2");
        assertThat(accounts.findById(household, owner, linked)).isPresent();
    }

    private UUID manualDebt(DebtType type) {
        return accounts.insertManual(
                household,
                owner,
                new NewManualAccount(
                        "My Loan",
                        "Hand Typed",
                        null,
                        AccountKind.DEBT,
                        "USD",
                        new BigDecimal("6.500"),
                        null,
                        UpdateReminder.NEVER,
                        type));
    }

    private UUID linkedDebt(String rawType, String rawSubtype) {
        return accounts.insertLinked(
                household,
                owner,
                new NewLinkedAccount(
                        connectionId,
                        "acc-" + UUID.randomUUID(),
                        "Plaid Loan",
                        "Bank",
                        "1234",
                        rawType,
                        rawSubtype,
                        AccountKind.DEBT,
                        true,
                        "USD",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null));
    }

    private Account mergedInto(UUID manual, UUID linked) {
        merge.mergeLinkedIntoManual(household, linked, manual);
        return accounts.findById(household, owner, manual).orElseThrow();
    }

    private UUID manualRetirement() {
        return accounts.insertManual(
                household,
                owner,
                new NewManualAccount(
                        "My 401k",
                        "Hand Typed",
                        null,
                        AccountKind.RETIREMENT,
                        "USD",
                        null,
                        null,
                        UpdateReminder.NEVER));
    }

    private UUID linkedRetirement(String rawSubtype) {
        return accounts.insertLinked(
                household,
                owner,
                new NewLinkedAccount(
                        connectionId,
                        "acc-" + UUID.randomUUID(),
                        "Plaid 401k",
                        "Bank",
                        "1234",
                        "investment",
                        rawSubtype,
                        AccountKind.RETIREMENT,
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
    void theBanksRothAnswerReachesTheMergedAccount() {
        UUID manual = manualRetirement();

        Account merged = mergedInto(manual, linkedRetirement("roth 401k"));

        assertThat(merged.taxTreatment()).isEqualTo("roth");
    }

    @Test
    void anOwnerSetTaxTreatmentWinsOverTheBank() {
        UUID manual = manualRetirement();
        accounts.setTaxTreatment(household, manual, "pre_tax");

        Account merged = mergedInto(manual, linkedRetirement("roth"));

        assertThat(merged.taxTreatment()).isEqualTo("pre_tax");
    }

    @Test
    void theBanksDebtTypeWinsWhenItIsSpecific() {
        UUID manual = manualDebt(DebtType.OTHER);

        Account merged = mergedInto(manual, linkedDebt("credit", "credit card"));

        assertThat(merged.debtType()).isEqualTo(DebtType.CARD);
    }

    @Test
    void theTypedDebtTypeIsKeptWhenTheBankSaysOther() {
        UUID manual = manualDebt(DebtType.MORTGAGE);

        Account merged = mergedInto(manual, linkedDebt("loan", "personal"));

        assertThat(merged.debtType()).isEqualTo(DebtType.MORTGAGE);
    }

    @Test
    void paysInFullIsClearedWhenTheResultIsNotACard() {
        UUID manual = manualDebt(DebtType.CARD);
        accounts.setFacts(household, manual, DebtType.CARD, true, false, null);

        Account merged = mergedInto(manual, linkedDebt("loan", "auto"));

        assertThat(merged.debtType()).isEqualTo(DebtType.AUTO);
        assertThat(merged.paysInFull()).isFalse();
    }

    @Test
    void paysInFullIsKeptWhenTheResultIsStillACard() {
        UUID manual = manualDebt(DebtType.CARD);
        accounts.setFacts(household, manual, DebtType.CARD, true, false, null);

        Account merged = mergedInto(manual, linkedDebt("loan", "personal"));

        assertThat(merged.debtType()).isEqualTo(DebtType.CARD);
        assertThat(merged.paysInFull()).isTrue();
    }
}
