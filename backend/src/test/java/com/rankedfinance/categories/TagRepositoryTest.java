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
import com.rankedfinance.common.Visibility;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.math.BigDecimal;
import java.time.LocalDate;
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
    TagRepository.class,
    CategoryRuleRepository.class,
    AccountRepository.class
})
class TagRepositoryTest {

    @Autowired TagRepository tags;
    @Autowired CategoryRuleRepository rules;
    @Autowired AccountRepository accounts;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID member;
    UUID household;
    UUID shared;
    UUID membersPrivate;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        member = TestOwner.addMember(jdbc, household, "member@example.com", "Member");
        shared = account(owner, Visibility.SHARED);
        membersPrivate = account(member, Visibility.PRIVATE);
    }

    private UUID account(UUID person, String visibility) {
        return accounts.insertManual(
                household,
                person,
                new NewManualAccount(
                        "Cash",
                        null,
                        null,
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        UpdateReminder.NEVER,
                        null,
                        visibility));
    }

    private UUID add(UUID accountId, String merchantKey) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, date, amount,
                          currency, pending, description, merchant_key)
                        values (:id, :h, :a, :date, :amount, 'USD', false, 'x', :key)
                        """)
                .param("id", id)
                .param("h", household)
                .param("a", accountId)
                .param("date", LocalDate.of(2026, 11, 3))
                .param("amount", new BigDecimal("-5.00"))
                .param("key", merchantKey)
                .update();
        return id;
    }

    /** The transaction's tags as "name/source", by name. */
    private List<String> on(UUID transactionId) {
        return jdbc.sql(
                        """
                        select g.name || '/' || tt.source from transaction_tags tt
                        join tags g on g.id = tt.tag_id
                        where tt.transaction_id = :id order by g.name
                        """)
                .param("id", transactionId)
                .query(String.class)
                .list();
    }

    private List<String> removedFrom(UUID transactionId) {
        return jdbc.sql(
                        """
                        select g.name from transaction_tag_removals x
                        join tags g on g.id = x.tag_id
                        where x.transaction_id = :id order by g.name
                        """)
                .param("id", transactionId)
                .query(String.class)
                .list();
    }

    private void put(UUID tag, UUID... transactionIds) {
        tags.bulkUpdateTags(household, List.of(transactionIds), Set.of(tag), Set.of());
    }

    private UUID ruleAdding(String merchantKey, UUID... tagIds) {
        UUID rule = rules.ensureUserRule(household, merchantKey).id();
        tags.addRuleTags(household, rule, List.of(tagIds));
        return rule;
    }

    @Test
    void createsRenamesRecolorsAndDeletes() {
        UUID trip = tags.create(household, "trip", "sky");
        UUID art = tags.create(household, "Art", "rose");

        assertThat(tags.list(household, owner))
                .containsExactly(
                        new TagView(art, "Art", "rose", 0), new TagView(trip, "trip", "sky", 0));
        assertThat(tags.colors(household)).containsExactlyInAnyOrder("sky", "rose");
        assertThat(tags.findAllIds(household)).containsExactlyInAnyOrder(trip, art);
        assertThat(tags.findByIds(household, List.of(art, UUID.randomUUID())))
                .containsExactly(new TagChip(art, "Art", "rose"));

        // Its own name in another case isn't a clash.
        assertThat(tags.update(household, trip, "Trip", "teal")).isTrue();
        assertThat(tags.find(household, owner, trip))
                .contains(new TagView(trip, "Trip", "teal", 0));

        UUID row = add(shared, "SHOP");
        put(trip, row);
        assertThat(tags.delete(household, trip)).isTrue();
        assertThat(on(row)).isEmpty();
        assertThat(tags.delete(household, trip)).isFalse();
        assertThat(tags.update(household, trip, "Trip", "teal")).isFalse();
    }

    @Test
    void aNameIsUniqueInTheHouseholdWhateverItsCase() {
        tags.create(household, "Trip", "sky");
        assertConflict(() -> tags.create(household, "TRIP", "rose"));
    }

    @Test
    void renamingToAnotherTagsNameIsAConflict() {
        tags.create(household, "Trip", "sky");
        UUID art = tags.create(household, "Art", "rose");
        assertConflict(() -> tags.update(household, art, "trip", "rose"));
    }

    @Test
    void anotherHouseholdMayUseTheSameName() {
        tags.create(household, "Trip", "sky");
        UUID elsewhere =
                TestOwner.householdOf(
                        jdbc, TestOwner.createPerson(jdbc, "other@example.com", "Other"));
        TestHousehold.run(
                elsewhere,
                () -> {
                    tags.create(elsewhere, "Trip", "sky");
                    assertThat(tags.list(elsewhere, owner)).hasSize(1);
                });
        assertThat(tags.list(household, owner)).hasSize(1);
    }

    private static void assertConflict(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT));
    }

    @Test
    void countsOnlyWhatTheViewerSees() {
        UUID trip = tags.create(household, "Trip", "sky");
        UUID parent = add(shared, "SHOP");
        UUID line = add(shared, "SHOP");
        jdbc.sql("update transactions set parent_transaction_id = :p where id = :id")
                .param("p", parent)
                .param("id", line)
                .update();
        put(trip, add(shared, "SHOP"), parent, line, add(membersPrivate, "SECRET"));

        assertThat(tags.find(household, owner, trip).orElseThrow().transactionCount()).isEqualTo(2);
        assertThat(tags.find(household, member, trip).orElseThrow().transactionCount())
                .isEqualTo(3);
        assertThat(tags.list(household, owner).getFirst().transactionCount()).isEqualTo(2);
    }

    @Test
    void settingTagsRemembersWhatWasTakenOff() {
        UUID a = tags.create(household, "A", "sky");
        UUID b = tags.create(household, "B", "rose");
        UUID c = tags.create(household, "C", "teal");
        UUID row = add(shared, "SHOP");
        ruleAdding("SHOP", a, b);
        tags.applyTagRules(household, List.of(row));
        assertThat(on(row)).containsExactly("A/rule", "B/rule");

        tags.setTransactionTags(household, row, Set.of(a, c));

        assertThat(on(row)).containsExactly("A/rule", "C/user");
        assertThat(removedFrom(row)).containsExactly("B");

        // Neither running the rules again nor for the whole merchant brings B back.
        tags.applyTagRules(household, List.of(row));
        tags.applyTagRulesForMerchant(household, "SHOP");
        assertThat(on(row)).containsExactly("A/rule", "C/user");

        // Adding it by hand does, and forgets the removal.
        tags.setTransactionTags(household, row, Set.of(a, b, c));
        assertThat(on(row)).containsExactly("A/rule", "B/user", "C/user");
        assertThat(removedFrom(row)).isEmpty();
    }

    @Test
    void bulkAddsAndRemoves() {
        UUID a = tags.create(household, "A", "sky");
        UUID b = tags.create(household, "B", "rose");
        UUID first = add(shared, "SHOP");
        UUID second = add(shared, "SHOP");
        put(a, first);

        tags.bulkUpdateTags(household, List.of(first, second), Set.of(b), Set.of(a));

        assertThat(on(first)).containsExactly("B/user");
        assertThat(on(second)).containsExactly("B/user");
        assertThat(removedFrom(first)).containsExactly("A");
        // A was never on the second one, so nothing was taken off it.
        assertThat(removedFrom(second)).isEmpty();
    }

    @Test
    void rulesTagEveryAccountsRowsAndNeverRemove() {
        UUID a = tags.create(household, "A", "sky");
        UUID b = tags.create(household, "B", "rose");
        UUID mine = add(shared, "SHOP");
        UUID theirs = add(membersPrivate, "SHOP");
        UUID other = add(shared, "OTHER");
        put(b, mine);
        put(a, mine);
        ruleAdding("shop", a);

        tags.applyTagRulesForMerchant(household, "SHOP");

        // A tag put on by hand stays the person's own.
        assertThat(on(mine)).containsExactly("A/user", "B/user");
        assertThat(on(theirs)).containsExactly("A/rule");
        assertThat(on(other)).isEmpty();
    }

    @Test
    void mergeMovesTransactionsRulesAndRemovals() {
        UUID from = tags.create(household, "From", "sky");
        UUID into = tags.create(household, "Into", "rose");
        UUID both = add(shared, "SHOP");
        UUID onlyFrom = add(membersPrivate, "SHOP");
        UUID fromAfterIntoRemoved = add(shared, "SHOP");
        UUID fromRemoved = add(shared, "SHOP");
        UUID fromRemovedIntoOn = add(shared, "SHOP");
        UUID rule = ruleAdding("ELSEWHERE", from, into);
        UUID fromRule = ruleAdding("ONLY FROM", from);
        // "both": Into from a rule, From by hand.
        jdbc.sql(
                        "insert into transaction_tags (transaction_id, tag_id, household_id, source)"
                                + " values (:t, :tag, :h, 'rule')")
                .param("t", both)
                .param("tag", into)
                .param("h", household)
                .update();
        put(into, fromAfterIntoRemoved, fromRemovedIntoOn);
        tags.setTransactionTags(household, fromAfterIntoRemoved, Set.of(from));
        put(from, both, onlyFrom, fromRemoved, fromRemovedIntoOn);
        tags.bulkUpdateTags(
                household, List.of(fromRemoved, fromRemovedIntoOn), Set.of(), Set.of(from));

        tags.merge(household, from, into);

        assertThat(tags.findAllIds(household)).containsExactly(into);
        assertThat(on(both)).containsExactly("Into/user");
        assertThat(on(onlyFrom)).containsExactly("Into/user");
        assertThat(on(fromAfterIntoRemoved)).containsExactly("Into/user");
        assertThat(removedFrom(fromAfterIntoRemoved)).isEmpty();
        assertThat(on(fromRemoved)).isEmpty();
        assertThat(removedFrom(fromRemoved)).containsExactly("Into");
        assertThat(on(fromRemovedIntoOn)).containsExactly("Into/user");
        assertThat(removedFrom(fromRemovedIntoOn)).isEmpty();
        assertThat(
                        jdbc.sql("select rule_id from category_rule_tags where tag_id = :t")
                                .param("t", into)
                                .query(UUID.class)
                                .list())
                .containsExactlyInAnyOrder(rule, fromRule);
    }

    @Test
    void loadsAPageOfTagsInOneRead() {
        UUID b = tags.create(household, "b", "sky");
        UUID a = tags.create(household, "A", "rose");
        UUID two = add(shared, "SHOP");
        UUID none = add(shared, "SHOP");
        put(a, two);
        put(b, two);

        var byId = tags.tagsByTransactions(household, List.of(two, none));

        assertThat(byId).containsOnlyKeys(two);
        assertThat(byId.get(two))
                .containsExactly(new TagChip(a, "A", "rose"), new TagChip(b, "b", "sky"));
        assertThat(tags.tagsByTransactions(household, List.of())).isEmpty();
    }
}
