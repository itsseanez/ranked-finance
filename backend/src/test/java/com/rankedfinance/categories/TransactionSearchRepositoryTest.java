package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.user.UserRepository;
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
    TestcontainersConfiguration.class,
    TransactionSearchRepository.class,
    AccountRepository.class,
    UserRepository.class
})
class TransactionSearchRepositoryTest {

    @Autowired TransactionSearchRepository repository;
    @Autowired AccountRepository accounts;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;
    UUID checking;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        checking = account(household, owner, "Checking");
    }

    private UUID account(UUID householdId, UUID ownerId, String name) {
        return accounts.insertManual(
                householdId,
                ownerId,
                new NewManualAccount(
                        name,
                        null,
                        "1234",
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private UUID add(
            UUID accountId,
            String date,
            String merchant,
            String description,
            boolean pending,
            UUID parent) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, merchant, merchant_key,
                          parent_transaction_id)
                        values (:id, (select household_id from accounts where id = :a), :a, :p, :date, -5.00, 'USD', :pending, :d, :m, :k, :parent)
                        """)
                .param("id", id)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", LocalDate.parse(date))
                .param("pending", pending)
                .param("d", description)
                .param("m", merchant)
                .param("k", MerchantKey.of(merchant, description))
                .param("parent", parent)
                .update();
        return id;
    }

    private UUID add(String date, String merchant, String description) {
        return add(checking, date, merchant, description, false, null);
    }

    private TransactionSearchResult search(String q) {
        return repository.search(household, owner, q, 8);
    }

    @Test
    void findsByMerchantAndDescriptionNewestFirst() {
        UUID old = add("2026-10-01", "Amazon", "card");
        UUID byDescription = add("2026-11-01", null, "AMAZON MKTPLACE");
        UUID newest = add("2026-11-02", "amazon prime", "card");
        add("2026-11-03", "Cafe", "latte");

        TransactionSearchResult result = search("Amazon");

        assertThat(result.hits())
                .extracting(TransactionSearchResult.TransactionHit::id)
                .containsExactly(newest, byDescription, old);
        TransactionSearchResult.TransactionHit hit = result.hits().getFirst();
        assertThat(hit.accountId()).isEqualTo(checking);
        assertThat(hit.accountName()).isEqualTo("Checking");
        assertThat(hit.accountMask()).isEqualTo("1234");
        assertThat(hit.amount()).isEqualTo("-5.00");
        assertThat(hit.currency()).isEqualTo("USD");
    }

    @Test
    void limitCapsTheHits() {
        for (int i = 0; i < 12; i++) {
            add("2026-11-01", "Amazon", "card");
        }
        assertThat(repository.search(household, owner, "amazon", 3).hits()).hasSize(3);
    }

    @Test
    void privateAccountsOfOthersNeverMatch() {
        UUID other = TestOwner.addMember(jdbc, household, "other@example.com", "Other");
        UUID secret = account(household, owner, "Secret");
        jdbc.sql("update accounts set visibility = 'private' where id = :id")
                .param("id", secret)
                .update();
        add(secret, "2026-11-01", "Amazon", "gift", false, null);

        assertThat(search("amazon").hits()).hasSize(1);
        assertThat(repository.search(household, other, "amazon", 8).hits()).isEmpty();
    }

    @Test
    void otherHouseholdsNeverMatch() {
        UUID stranger = TestOwner.createPerson(jdbc, "stranger@example.com", "Stranger");
        UUID strangerHousehold = TestOwner.householdOf(jdbc, stranger);
        TestHousehold.enter(strangerHousehold);
        UUID theirs = account(strangerHousehold, stranger, "Theirs");
        add(theirs, "2026-11-01", "Amazon", "card", false, null);
        TestHousehold.enter(household);

        assertThat(search("amazon").hits()).isEmpty();
    }

    @Test
    void percentAndUnderscoreAreLiteral() {
        UUID sale = add("2026-11-01", "50% off", "card");
        add("2026-11-02", "500 items", "card");
        UUID underscore = add("2026-11-03", "a_b", "card");
        add("2026-11-04", "axb", "card");

        assertThat(search("50%").hits())
                .extracting(TransactionSearchResult.TransactionHit::id)
                .containsExactly(sale);
        assertThat(search("a_b").hits())
                .extracting(TransactionSearchResult.TransactionHit::id)
                .containsExactly(underscore);
    }

    @Test
    void pendingAndHiddenAccountsAreIncludedSplitLinesAreNot() {
        UUID pending = add(checking, "2026-11-01", "Amazon", "card", true, null);
        UUID hidden = account(household, owner, "Hidden");
        jdbc.sql("update accounts set hidden = true, closed_on = date '2026-01-01' where id = :id")
                .param("id", hidden)
                .update();
        UUID inHidden = add(hidden, "2026-11-02", "Amazon", "card", false, null);
        UUID parent = add("2026-11-03", "Amazon", "split purchase");
        add(checking, "2026-11-03", "Amazon", "line one", false, parent);
        add(checking, "2026-11-03", "Amazon", "line two", false, parent);

        assertThat(search("amazon").hits())
                .extracting(TransactionSearchResult.TransactionHit::id)
                .containsExactly(parent, inHidden, pending);
    }

    @Test
    void openIdIsTheNewestLineOfASplitPurchaseOtherwiseTheHitItself() {
        UUID plain = add("2026-11-01", "Amazon", "card");
        UUID parent = add("2026-11-03", "Amazon", "split purchase");
        add(checking, "2026-11-02", "Amazon", "older line", false, parent);
        UUID newestLine = add(checking, "2026-11-03", "Amazon", "newer line", false, parent);

        assertThat(search("amazon").hits())
                .extracting(
                        TransactionSearchResult.TransactionHit::id,
                        TransactionSearchResult.TransactionHit::openId)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(parent, newestLine),
                        org.assertj.core.groups.Tuple.tuple(plain, plain));
    }

    @Test
    void matchesTheCategoryNameToo() {
        UUID groceries = UUID.randomUUID();
        jdbc.sql(
                        "insert into categories (id, key, name, kind, position)"
                                + " values (:id, :key, 'Groceries', 'spending', 999)")
                .param("id", groceries)
                .param("key", "test.groceries." + groceries)
                .update();
        UUID shop = add("2026-11-01", "Corner Store", "card");
        add("2026-11-02", "Cafe", "latte");
        jdbc.sql("update transactions set category_id = :c where id = :id")
                .param("c", groceries)
                .param("id", shop)
                .update();

        assertThat(search("GROC").hits())
                .extracting(TransactionSearchResult.TransactionHit::id)
                .containsExactly(shop);
        assertThat(search("groc").hits().getFirst().categoryName()).isEqualTo("Groceries");
    }

    @Test
    void shortOrBlankQueryReturnsNothing() {
        add("2026-11-01", "Amazon", "card");

        assertThat(search("a").hits()).isEmpty();
        assertThat(search("  ").hits()).isEmpty();
        assertThat(search(null).hits()).isEmpty();
        assertThat(search("a").merchantKey()).isNull();
    }

    @Test
    void sharedMerchantKeyIsReported() {
        add("2026-11-01", "Amazon", "card");
        add("2026-11-02", "AMAZON #1234", "card");

        TransactionSearchResult result = search("ama");

        assertThat(result.merchantKey()).isEqualTo("AMAZON");
        assertThat(result.merchantName()).isEqualTo("AMAZON #1234");
    }

    @Test
    void merchantKeyMatchingTheQueryNameIsReportedAmongOthers() {
        add("2026-11-01", "Amazon", "card");
        add("2026-11-02", "Amazon Prime", "card");

        assertThat(search("amazon").merchantKey()).isEqualTo("AMAZON");
        assertThat(search("amazon").merchantName()).isEqualTo("Amazon");
        assertThat(search("amaz").merchantKey()).isNull();
        assertThat(search("amaz").merchantName()).isNull();
    }
}
