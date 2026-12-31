package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
    AccountTransactionsRepository.class,
    TagRepository.class,
    AccountRepository.class,
    UserRepository.class,
    MerchantLogoRepository.class
})
class AccountTransactionsRepositoryTest {

    @Autowired AccountTransactionsRepository repository;
    @Autowired AccountRepository accounts;
    @Autowired MerchantLogoRepository logos;
    @Autowired TagRepository tags;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;
    UUID checking;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        checking = account("Checking");
    }

    private UUID account(String name) {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, owner),
                owner,
                new NewManualAccount(
                        name,
                        null,
                        null,
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private UUID add(
            UUID accountId,
            LocalDate date,
            String amount,
            String merchant,
            String description,
            boolean pending,
            UUID parent) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, merchant,
                          parent_transaction_id)
                        values (:id, (select household_id from accounts where id = :a), :a, :p, :date, :amount, 'USD', :pending, :d, :m, :parent)
                        """)
                .param("id", id)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .param("pending", pending)
                .param("d", description)
                .param("m", merchant)
                .param("parent", parent)
                .update();
        return id;
    }

    private UUID add(String date, String amount) {
        return add(checking, LocalDate.parse(date), amount, "Shop", "card", false, null);
    }

    private AccountTransactionPage page(String cursor, String q, Integer limit) {
        return repository.page(household, owner, checking, cursor, q, limit);
    }

    @Test
    void pagesNewestFirstWithAStableCursor() {
        // 120 rows over 40 days: three rows share each date, so the id breaks every tie.
        Set<UUID> expected = new HashSet<>();
        for (int i = 0; i < 120; i++) {
            expected.add(add(LocalDate.of(2026, 10, 1).plusDays(i / 3).toString(), "-1.00"));
        }

        List<TransactionRow> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            AccountTransactionPage p = page(cursor, null, 50);
            seen.addAll(p.items());
            cursor = p.nextCursor();
            pages++;
        } while (cursor != null);

        assertThat(pages).isEqualTo(3);
        assertThat(seen).hasSize(120);
        assertThat(seen.stream().map(TransactionRow::id))
                .containsExactlyInAnyOrderElementsOf(expected);
        assertThat(seen.stream().map(TransactionRow::id).distinct()).hasSize(120);
        assertThat(seen.stream().map(TransactionRow::date))
                .isSortedAccordingTo(java.util.Comparator.reverseOrder());
    }

    @Test
    void limitDefaultsToFiftyAndCapsAtOneHundred() {
        for (int i = 0; i < 130; i++) {
            add("2026-11-10", "-1.00");
        }
        assertThat(page(null, null, null).items()).hasSize(50);
        assertThat(page(null, null, 500).items()).hasSize(100);
    }

    @Test
    void monthFlowsCoverTheWholeMonth() {
        // November has 10 rows; the page of 3 shows only the newest. Two are money in.
        add("2026-11-20", "100.00");
        add("2026-11-19", "25.50");
        for (int i = 0; i < 8; i++) {
            add("2026-11-0" + (i + 1), "-10.25");
        }
        add("2026-10-31", "-5.00");

        AccountTransactionPage p = page(null, null, 3);

        assertThat(p.items()).hasSize(3);
        assertThat(p.months()).hasSize(1);
        MonthFlow november = p.months().getFirst();
        assertThat(november.month()).isEqualTo("2026-11");
        assertThat(november.moneyIn()).isEqualTo("125.50");
        assertThat(november.moneyOut()).isEqualTo("82.00");
        assertThat(november.count()).isEqualTo(10);
    }

    @Test
    void monthFlowsListEveryMonthOnThePageNewestFirst() {
        add("2026-11-02", "-1.00");
        add("2026-10-30", "-2.00");

        assertThat(page(null, null, 50).months())
                .extracting(MonthFlow::month, MonthFlow::moneyOut, MonthFlow::moneyIn)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("2026-11", "1.00", "0.00"),
                        org.assertj.core.groups.Tuple.tuple("2026-10", "2.00", "0.00"));
    }

    @Test
    void pendingIsListedButNotInTheTotals() {
        add("2026-11-05", "-10.00");
        add(checking, LocalDate.parse("2026-11-06"), "-99.00", "Shop", "card", true, null);

        AccountTransactionPage p = page(null, null, 50);

        assertThat(p.items()).hasSize(2);
        assertThat(p.items().getFirst().pending()).isTrue();
        MonthFlow november = p.months().getFirst();
        assertThat(november.moneyOut()).isEqualTo("10.00");
        assertThat(november.count()).isEqualTo(1);
    }

    @Test
    void splitLinesAreListedInsteadOfTheirParentAndTheParentIsCountedOnce() {
        UUID parent = add("2026-11-05", "-30.00");
        add(checking, LocalDate.parse("2026-11-05"), "-20.00", "Shop", "line a", false, parent);
        add(checking, LocalDate.parse("2026-11-05"), "-10.00", "Shop", "line b", false, parent);

        AccountTransactionPage p = page(null, null, 50);

        assertThat(p.items())
                .extracting(TransactionRow::description)
                .containsExactlyInAnyOrder("line a", "line b");
        assertThat(p.months().getFirst().moneyOut()).isEqualTo("30.00");
        assertThat(p.months().getFirst().count()).isEqualTo(1);
    }

    @Test
    void searchMatchesMerchantOrDescriptionAndEscapesWildcards() {
        add(
                checking,
                LocalDate.parse("2026-11-01"),
                "-1.00",
                "Acme",
                "Save 50% today",
                false,
                null);
        add(
                checking,
                LocalDate.parse("2026-11-02"),
                "-1.00",
                "Acme",
                "Save 500 today",
                false,
                null);
        add(checking, LocalDate.parse("2026-11-03"), "-1.00", "Cafe_X", "coffee", false, null);
        add(checking, LocalDate.parse("2026-11-04"), "-1.00", "CafeYX", "coffee", false, null);
        add(checking, LocalDate.parse("2026-11-05"), "-1.00", "Back\\slash", "x", false, null);
        add(checking, LocalDate.parse("2026-11-06"), "-1.00", "Other", "x", false, null);

        assertThat(page(null, "50%", 50).items())
                .extracting(TransactionRow::description)
                .containsExactly("Save 50% today");
        assertThat(page(null, "CAFE_x", 50).items())
                .extracting(TransactionRow::merchant)
                .containsExactly("Cafe_X");
        assertThat(page(null, "back\\s", 50).items())
                .extracting(TransactionRow::merchant)
                .containsExactly("Back\\slash");
        // Description match, any case.
        assertThat(page(null, "SAVE", 50).items()).hasSize(2);
        // The month totals ignore the search.
        assertThat(page(null, "50%", 50).months().getFirst().count()).isEqualTo(6);
    }

    @Test
    void onlyThisAccountsRowsAreListed() {
        add("2026-11-01", "-1.00");
        UUID savings = account("Savings");
        add(savings, LocalDate.parse("2026-11-02"), "-7.00", "Shop", "card", false, null);

        AccountTransactionPage p = page(null, null, 50);

        assertThat(p.items()).hasSize(1);
        assertThat(p.months().getFirst().moneyOut()).isEqualTo("1.00");
    }

    @Test
    void anotherHouseholdsAccountIsNotFound() {
        add("2026-11-01", "-1.00");

        assertThatThrownBy(
                        () -> repository.page(UUID.randomUUID(), owner, checking, null, null, 50))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(
                        () -> repository.page(household, owner, UUID.randomUUID(), null, null, 50))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void aBadCursorIsRejected() {
        assertThatThrownBy(() -> page("not-a-cursor", null, 50)).isInstanceOf(ApiException.class);
    }

    private UUID addWithKey(String merchant, String key) {
        UUID id =
                add(
                        checking,
                        LocalDate.parse("2026-11-01"),
                        "-1.00",
                        merchant,
                        "card",
                        false,
                        null);
        jdbc.sql("update transactions set merchant_key = :k where id = :id")
                .param("k", key)
                .param("id", id)
                .update();
        return id;
    }

    private TransactionRow row(UUID id) {
        return page(null, null, 50).items().stream()
                .filter(r -> r.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private UUID logoId(String key) {
        return jdbc.sql(
                        "select id from merchant_logos where household_id = :u and merchant_key = :k")
                .param("u", household)
                .param("k", key)
                .query(UUID.class)
                .single();
    }

    @Test
    void rowCarriesItsMerchantsLogo() {
        UUID tx = addWithKey("Blue Bottle", "blue bottle");
        logos.save(household, "blue bottle", new byte[] {1, 2}, "#112233", java.time.Instant.now());

        TransactionRow r = row(tx);

        assertThat(r.merchantLogoId()).isEqualTo(logoId("blue bottle"));
        assertThat(r.merchantLogoColor()).isEqualTo("#112233");
    }

    @Test
    void failedLogoIsNotShown() {
        UUID tx = addWithKey("Blue Bottle", "blue bottle");
        logos.save(household, "blue bottle", null, null, java.time.Instant.now());

        TransactionRow r = row(tx);

        assertThat(r.merchantLogoId()).isNull();
        assertThat(r.merchantLogoColor()).isNull();
    }

    // A logo stored for another merchant never attaches; another household's logo for the same
    // merchant is checked below.
    @Test
    void anotherMerchantsLogoIsNotShown() {
        UUID tx = addWithKey("Blue Bottle", "blue bottle");
        logos.save(household, "other shop", new byte[] {1}, "#112233", java.time.Instant.now());

        assertThat(row(tx).merchantLogoId()).isNull();
        assertThat(page(null, null, 50).items()).hasSize(1);
    }

    @Test
    void anotherHouseholdsLogoIsNotShown() {
        UUID tx = addWithKey("Blue Bottle", "blue bottle");
        UUID other =
                TestOwner.householdOf(
                        jdbc, TestOwner.createPerson(jdbc, "other@example.com", "Other"));
        TestHousehold.run(
                other,
                () ->
                        logos.save(
                                other,
                                "blue bottle",
                                new byte[] {1},
                                "#112233",
                                java.time.Instant.now()));

        assertThat(row(tx).merchantLogoId()).isNull();
    }

    @Test
    void aroundReturnsThePageContainingTheRow() {
        UUID target = null;
        for (int i = 0; i < 120; i++) {
            UUID id = add(LocalDate.of(2026, 10, 1).plusDays(i / 3).toString(), "-1.00");
            if (i == 50) {
                target = id; // 70-ish rows are newer: the second page
            }
        }

        AccountTransactionPage p = repository.around(household, owner, checking, target, 50);

        assertThat(p.items()).hasSize(50);
        assertThat(p.items().stream().map(TransactionRow::id)).contains(target);
        // The cursor continues exactly where the page ended, with no gap or overlap.
        AccountTransactionPage next = page(p.nextCursor(), null, 50);
        assertThat(next.items().getFirst().id())
                .isNotIn(p.items().stream().map(TransactionRow::id).toList());
        assertThat(p.items().size() + next.items().size()).isLessThanOrEqualTo(120);
    }

    @Test
    void aroundANewRowIsTheFirstPage() {
        for (int i = 0; i < 60; i++) {
            add("2026-10-01", "-1.00");
        }
        UUID newest = add("2026-12-01", "-1.00");

        AccountTransactionPage p = repository.around(household, owner, checking, newest, 50);

        assertThat(p.items().getFirst().id()).isEqualTo(newest);
    }

    @Test
    void aroundForAnotherAccountsRowIs404() {
        UUID savings = account("Savings");
        UUID elsewhere =
                add(savings, LocalDate.parse("2026-11-01"), "-1.00", "Shop", "card", false, null);

        assertThatThrownBy(() -> repository.around(household, owner, checking, elsewhere, 50))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(
                        () -> repository.around(household, owner, checking, UUID.randomUUID(), 50))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void aroundASplitParentReturnsThePageWithItsLines() {
        for (int i = 0; i < 120; i++) {
            add(LocalDate.of(2026, 10, 1).plusDays(i / 3).toString(), "-1.00");
        }
        UUID parent =
                add(checking, LocalDate.parse("2026-10-05"), "-9.00", "Shop", "split", false, null);
        UUID lineOne =
                add(checking, LocalDate.parse("2026-10-05"), "-4.00", "Shop", "one", false, parent);
        UUID lineTwo =
                add(checking, LocalDate.parse("2026-10-05"), "-5.00", "Shop", "two", false, parent);

        AccountTransactionPage p = repository.around(household, owner, checking, parent, 50);

        List<UUID> ids = p.items().stream().map(TransactionRow::id).toList();
        assertThat(ids).doesNotContain(parent);
        assertThat(ids).containsAnyOf(lineOne, lineTwo);
    }

    @Test
    void aroundARowOnAnotherMembersPrivateAccountIs404() {
        UUID other = TestOwner.addMember(jdbc, household, "other@example.com", "Other");
        UUID secret = account("Secret");
        jdbc.sql("update accounts set visibility = 'private' where id = :id")
                .param("id", secret)
                .update();
        UUID row = add(secret, LocalDate.parse("2026-11-01"), "-1.00", "Shop", "card", false, null);

        assertThat(repository.around(household, owner, secret, row, 50).items()).hasSize(1);
        assertThatThrownBy(() -> repository.around(household, other, secret, row, 50))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void rowsCarryTheirTagsAndTheTagFilterNarrowsThem() {
        UUID both = add("2026-11-05", "-1.00");
        UUID one = add("2026-11-04", "-2.00");
        UUID none = add("2026-11-03", "-3.00");
        UUID trip = tags.create(household, "Trip", "sky");
        UUID art = tags.create(household, "art", "rose");
        tags.bulkUpdateTags(household, List.of(both), Set.of(trip, art), Set.of());
        tags.bulkUpdateTags(household, List.of(one), Set.of(art), Set.of());

        // Tags come by name, whatever its case.
        assertThat(page(null, null, null).items())
                .extracting(r -> r.tags().stream().map(TagChip::name).toList())
                .containsExactly(List.of("art", "Trip"), List.of("art"), List.of());

        assertThat(filtered(Set.of(trip), false)).containsExactly(both);
        assertThat(filtered(Set.of(trip, art), false)).containsExactly(both, one);
        assertThat(filtered(Set.of(), true)).containsExactly(none);
        assertThat(filtered(Set.of(trip), true)).containsExactly(both, none);
    }

    private List<UUID> filtered(Set<UUID> tagIds, boolean untagged) {
        var filter = new AccountTransactionsRepository.TagFilter(tagIds, untagged);
        return repository
                .page(household, owner, checking, null, null, filter, null)
                .items()
                .stream()
                .map(TransactionRow::id)
                .toList();
    }
}
