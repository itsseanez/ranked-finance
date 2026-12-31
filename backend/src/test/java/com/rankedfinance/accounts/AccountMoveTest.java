package com.rankedfinance.accounts;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asMember;
import static com.rankedfinance.TestOwner.inHousehold;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * An account's owner moves it to another household they belong to: the account, its transactions,
 * snapshots, and transfer suggestions go together (through the definer function move_account, V39),
 * and both households' totals are recomputed. The app runs as its own role here, so the function is
 * exercised as {@code rankedfinance_app}, under row-level security.
 */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import({TestcontainersConfiguration.class, FixedClock.class})
class AccountMoveTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 27);
    static final LocalDate OCT_5 = LocalDate.of(2026, 10, 5);

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired AccountRepository accounts;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired MembershipRepository memberships;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired ApplicationEvents events;

    UUID ann;
    UUID a;
    UUID bob;
    UUID b;
    RequestPostProcessor asAnn;

    @BeforeEach
    void twoHouseholds() {
        ann = TestOwner.create(jdbc);
        a = TestOwner.householdOf(jdbc, ann);
        bob = TestOwner.createPerson(jdbc, "bob@example.com", "Bob");
        b = TestOwner.householdOf(jdbc, bob);
        memberships.add(b, ann, Role.MEMBER);
        TestHousehold.enter(a);
        asAnn = asAdmin(ann, TestOwner.EMAIL);
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID cash(UUID household, UUID owner, String name) {
        return TestHousehold.call(
                household,
                () -> {
                    UUID id =
                            accounts.insertManual(
                                    household,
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
                    accounts.upsertSnapshot(household, id, TODAY, new BigDecimal("100.00"));
                    accounts.upsertSnapshot(
                            household, id, LocalDate.of(2026, 10, 1), new BigDecimal("80.00"));
                    return id;
                });
    }

    private UUID transaction(UUID household, UUID accountId, LocalDate date, String amount) {
        UUID id = UUID.randomUUID();
        TestHousehold.run(
                household,
                () ->
                        jdbc.sql(
                                        """
                                        insert into transactions (id, household_id, account_id,
                                          provider_transaction_id, date, amount, currency,
                                          pending, description)
                                        values (:id, :h, :a, :p, :date, :amount, 'USD', false, 'x')
                                        """)
                                .param("id", id)
                                .param("h", household)
                                .param("a", accountId)
                                .param("p", id.toString())
                                .param("date", date)
                                .param("amount", new BigDecimal(amount))
                                .update());
        return id;
    }

    private void recompute(UUID household, Set<YearMonth> months) {
        TestHousehold.run(
                household,
                () ->
                        new TransactionTemplate(transactionManager)
                                .executeWithoutResult(
                                        s -> monthlyTotals.recompute(household, months)));
    }

    /** Spending and income per month (transfers count as neither). */
    private Map<LocalDate, BigDecimal> totals(UUID household) {
        return TestHousehold.call(
                household,
                () ->
                        jdbc
                                .sql(
                                        "select m.month, sum(m.amount) as total"
                                                + " from monthly_totals m"
                                                + " join categories c on c.id = m.category_id"
                                                + " where m.household_id = :h"
                                                + " and c.kind <> 'transfer' group by m.month")
                                .param("h", household)
                                .query(
                                        (rs, i) ->
                                                Map.entry(
                                                        rs.getDate("month").toLocalDate(),
                                                        rs.getBigDecimal("total")))
                                .list()
                                .stream()
                                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
    }

    private int count(UUID household, String table, UUID accountId) {
        return TestHousehold.call(
                household,
                () ->
                        jdbc.sql(
                                        "select count(*) from "
                                                + table
                                                + " where account_id = :id and household_id = :h")
                                .param("id", accountId)
                                .param("h", household)
                                .query(Integer.class)
                                .single());
    }

    private ResultActions move(RequestPostProcessor who, UUID id, UUID to) throws Exception {
        return mvc.perform(
                post("/api/v1/accounts/" + id + "/move")
                        .with(who)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"householdId\":\"" + to + "\"}"));
    }

    private UUID categoryId(String key) {
        return jdbc.sql("select id from categories where key = :k")
                .param("k", key)
                .query(UUID.class)
                .single();
    }

    @Test
    void moveCarriesTransactionsAndSnapshots() throws Exception {
        UUID account = cash(a, ann, "Mine");
        UUID out = transaction(a, account, OCT_5, "-25.00");
        UUID in = transaction(a, account, OCT_5, "25.00");
        TestHousehold.run(
                a,
                () ->
                        jdbc.sql(
                                        "insert into transfer_suggestions (id, household_id,"
                                                + " out_transaction_id, in_transaction_id, state)"
                                                + " values (gen_random_uuid(), :h, :o, :i, 'open')")
                                .param("h", a)
                                .param("o", out)
                                .param("i", in)
                                .update());

        move(asAnn, account, b)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(account.toString()));

        assertThat(count(a, "transactions", account)).isZero();
        assertThat(count(a, "balance_snapshots", account)).isZero();
        assertThat(count(b, "transactions", account)).isEqualTo(2);
        assertThat(count(b, "balance_snapshots", account)).isEqualTo(2);
        // A suggestion with both sides on the account goes with it.
        assertThat(
                        TestHousehold.call(
                                b,
                                () ->
                                        jdbc.sql(
                                                        "select count(*) from transfer_suggestions"
                                                                + " where household_id = :h")
                                                .param("h", b)
                                                .query(Integer.class)
                                                .single()))
                .isEqualTo(1);
        // Ann sees it in B, and no longer in A; owner and visibility stay.
        mvc.perform(get("/api/v1/accounts/" + account).with(asAnn).with(inHousehold(b)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value("100.00"))
                .andExpect(jsonPath("$.ownedByYou").value(true))
                .andExpect(jsonPath("$.visibility").value("shared"));
        mvc.perform(get("/api/v1/accounts/" + account).with(asAdmin(ann, TestOwner.EMAIL)))
                .andExpect(status().isNotFound());
    }

    @Test
    void moveRecomputesBothHouseholds() throws Exception {
        UUID moving = cash(a, ann, "Mine");
        UUID stays = cash(a, ann, "Joint");
        UUID bobs = cash(b, bob, "Bob's");
        transaction(a, moving, OCT_5, "-25.00");
        transaction(a, moving, LocalDate.of(2026, 9, 5), "-40.00");
        transaction(a, stays, OCT_5, "-10.00");
        transaction(b, bobs, OCT_5, "-1.00");
        recompute(a, Set.of(YearMonth.of(2026, 9), YearMonth.of(2026, 10)));
        recompute(b, Set.of(YearMonth.of(2026, 10)));

        move(asAnn, moving, b).andExpect(status().isOk());

        assertThat(totals(a))
                .containsEntry(LocalDate.of(2026, 10, 1), new BigDecimal("-10.00"))
                .doesNotContainKey(LocalDate.of(2026, 9, 1));
        assertThat(totals(b))
                .containsEntry(LocalDate.of(2026, 10, 1), new BigDecimal("-26.00"))
                .containsEntry(LocalDate.of(2026, 9, 1), new BigDecimal("-40.00"));
        // Both households re-evaluate today's rank.
        assertThat(events.stream(AccountsChanged.class).map(AccountsChanged::householdId))
                .contains(a, b);
    }

    /** The household's stored rank days and history before today, as text, oldest first. */
    private java.util.List<String> pastRankRecords(UUID household) {
        return TestHousehold.call(
                household,
                () -> {
                    java.util.List<String> rows = new java.util.ArrayList<>();
                    rows.addAll(
                            jdbc.sql(
                                            "select 'day ' || date || ' ' || statuses::text"
                                                    + " || ' ' || skipped from rank_days"
                                                    + " where household_id = :h and date < :today"
                                                    + " order by date")
                                    .param("h", household)
                                    .param("today", TODAY)
                                    .query(String.class)
                                    .list());
                    rows.addAll(
                            jdbc.sql(
                                            "select 'history ' || id || ' ' || date || ' '"
                                                    + " || coalesce(rank, '-') || ' ' || kind"
                                                    + " from rank_history"
                                                    + " where household_id = :h and date < :today"
                                                    + " order by date, id")
                                    .param("h", household)
                                    .param("today", TODAY)
                                    .query(String.class)
                                    .list());
                    return rows;
                });
    }

    private void storeRankRecords(UUID household, String rank) {
        TestHousehold.run(
                household,
                () -> {
                    for (int i = 1; i <= 3; i++) {
                        jdbc.sql(
                                        "insert into rank_days (household_id, date, statuses,"
                                                + " skipped) values (:h, :date,"
                                                + " ('{\"' || :rank || '\": \"met\"}')::jsonb,"
                                                + " false)")
                                .param("h", household)
                                .param("date", TODAY.minusDays(i))
                                .param("rank", rank)
                                .update();
                    }
                    jdbc.sql(
                                    "insert into rank_history (id, household_id, date, rank, kind)"
                                            + " values (gen_random_uuid(), :h, :date, :rank,"
                                            + " 'earned')")
                            .param("h", household)
                            .param("date", TODAY.minusDays(20))
                            .param("rank", rank)
                            .update();
                });
    }

    // Stored rank history and past rank days are never rewritten by a move; only today is
    // re-evaluated, in both households.
    @Test
    void moveLeavesBothHouseholdsPastRanksAlone() throws Exception {
        UUID moving = cash(a, ann, "Mine");
        transaction(a, moving, OCT_5, "-25.00");
        storeRankRecords(a, "iron");
        storeRankRecords(b, "bronze");
        var beforeA = pastRankRecords(a);
        var beforeB = pastRankRecords(b);
        assertThat(beforeA).hasSize(4);
        assertThat(beforeB).hasSize(4);

        move(asAnn, moving, b).andExpect(status().isOk());

        assertThat(pastRankRecords(a)).isEqualTo(beforeA);
        assertThat(pastRankRecords(b)).isEqualTo(beforeB);
        // Today was re-evaluated in both, so the rank code did run over these households.
        for (UUID household : new UUID[] {a, b}) {
            assertThat(
                            TestHousehold.call(
                                    household,
                                    () ->
                                            jdbc.sql(
                                                            "select count(*) from rank_days"
                                                                    + " where household_id = :h"
                                                                    + " and date = :today")
                                                    .param("h", household)
                                                    .param("today", TODAY)
                                                    .query(Integer.class)
                                                    .single()))
                    .isEqualTo(1);
        }
    }

    // The same bank linked in both households: the target already has these transactions (one
    // provider id per household), so the move is a conflict, not a server error, and nothing moves.
    @Test
    void movingIntoAHouseholdWithTheSameBankTransactionsIsAConflict() throws Exception {
        UUID mine = cash(a, ann, "Mine");
        UUID bobs = cash(b, bob, "Bob's copy");
        UUID moving = transaction(a, mine, OCT_5, "-25.00");
        UUID theirs = transaction(b, bobs, OCT_5, "-25.00");
        TestHousehold.run(
                b,
                () ->
                        jdbc.sql(
                                        "update transactions set provider_transaction_id = :p"
                                                + " where id = :id")
                                .param("p", moving.toString())
                                .param("id", theirs)
                                .update());

        move(asAnn, mine, b)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("conflict"))
                .andExpect(
                        jsonPath("$.detail")
                                .value("This account's bank is also linked in that household."));

        assertThat(count(a, "transactions", mine)).isEqualTo(1);
        assertThat(count(a, "balance_snapshots", mine)).isEqualTo(2);
        mvc.perform(get("/api/v1/accounts/" + mine).with(asAnn)).andExpect(status().isOk());
    }

    @Test
    void moveRequiresMembershipInBoth() throws Exception {
        UUID account = cash(a, ann, "Mine");
        UUID carl = TestOwner.createPerson(jdbc, "carl@example.com", "Carl");
        UUID c = TestOwner.householdOf(jdbc, carl);

        // A household Ann doesn't belong to: 404, as for one that doesn't exist.
        move(asAnn, account, c).andExpect(status().isNotFound());
        move(asAnn, account, UUID.randomUUID()).andExpect(status().isNotFound());
        // A guest there can't bring accounts in.
        memberships.setRole(b, ann, Role.GUEST);
        move(asAnn, account, b)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("forbidden"));
        memberships.setRole(b, ann, Role.MEMBER);
        // Only the owner may move it; anyone else gets 404, as for an account that doesn't exist.
        UUID sam = TestOwner.addMember(jdbc, a, "sam@example.com", "Sam");
        memberships.add(b, sam, Role.MEMBER);
        move(asMember(sam, "sam@example.com"), account, b).andExpect(status().isNotFound());
        // Already there.
        move(asAnn, account, a).andExpect(status().isBadRequest());

        assertThat(accounts.findForJob(a, account)).isPresent();
    }

    @Test
    void moveIsRefusedWhileItsHouseholdUsesTheAccount() throws Exception {
        UUID fund = cash(a, ann, "Fund");
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", fund)
                .update();

        move(asAnn, fund, b)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("account_in_use"));

        assertThat(accounts.findForJob(a, fund)).isPresent();
    }

    @Test
    void splitTransferStaysATransferOnBothSides() throws Exception {
        UUID moving = cash(a, ann, "Mine");
        UUID stays = cash(a, ann, "Joint");
        UUID out = transaction(a, stays, OCT_5, "-50.00");
        UUID in = transaction(a, moving, OCT_5, "50.00");
        UUID otherOut = transaction(a, stays, OCT_5, "-7.00");
        UUID otherIn = transaction(a, moving, OCT_5, "7.00");
        UUID transfer = categoryId("transfer.between_accounts");
        jdbc.sql(
                        """
                        update transactions set category_id = :c, category_source = 'user',
                          transfer_pair_id = case id when :out then :in else :out end
                        where id in (:out, :in)
                        """)
                .param("c", transfer)
                .param("out", out)
                .param("in", in)
                .update();
        jdbc.sql(
                        "insert into transfer_suggestions (id, household_id, out_transaction_id,"
                                + " in_transaction_id, state)"
                                + " values (gen_random_uuid(), :h, :o, :i, 'open')")
                .param("h", a)
                .param("o", otherOut)
                .param("i", otherIn)
                .update();
        recompute(a, Set.of(YearMonth.of(2026, 10)));

        move(asAnn, moving, b).andExpect(status().isOk());

        record Row(UUID category, UUID pair) {}
        Row left =
                TestHousehold.call(
                        a,
                        () ->
                                jdbc.sql(
                                                "select category_id, transfer_pair_id"
                                                        + " from transactions where id = :id")
                                        .param("id", out)
                                        .query(
                                                (rs, i) ->
                                                        new Row(
                                                                rs.getObject(1, UUID.class),
                                                                rs.getObject(2, UUID.class)))
                                        .single());
        Row moved =
                TestHousehold.call(
                        b,
                        () ->
                                jdbc.sql(
                                                "select category_id, transfer_pair_id"
                                                        + " from transactions where id = :id")
                                        .param("id", in)
                                        .query(
                                                (rs, i) ->
                                                        new Row(
                                                                rs.getObject(1, UUID.class),
                                                                rs.getObject(2, UUID.class)))
                                        .single());
        // Each side keeps its transfer category, so neither becomes spending or income; the link
        // between them can't cross households, so it goes, as when an account is deleted.
        assertThat(left).isEqualTo(new Row(transfer, null));
        assertThat(moved).isEqualTo(new Row(transfer, null));
        // A suggestion with a side left behind is dropped in both households.
        for (UUID h : new UUID[] {a, b}) {
            assertThat(
                            TestHousehold.call(
                                    h,
                                    () ->
                                            jdbc.sql(
                                                            "select count(*) from"
                                                                    + " transfer_suggestions"
                                                                    + " where household_id = :h")
                                                    .param("h", h)
                                                    .query(Integer.class)
                                                    .single()))
                    .isZero();
        }
        // The transfer left behind still counts as neither spending nor income: A's October
        // total is only the uncategorized -7.00 still on the shared account.
        assertThat(totals(a)).containsEntry(LocalDate.of(2026, 10, 1), new BigDecimal("-7.00"));
    }

    @Test
    void theMoveFunctionIsADefinerOnlyTheAppRoleRuns() {
        // Like the V36 lookups: runs as its owner, pins search_path, and is revoked from public.
        assertThat(
                        jdbc.sql(
                                        """
                                        select p.prosecdef
                                          and 'search_path=public, pg_temp' = any(p.proconfig)
                                          and has_function_privilege('rankedfinance_app', p.oid,
                                                                     'execute')
                                          and not exists (
                                            select 1 from aclexplode(p.proacl) x
                                            where x.grantee = 0 and x.privilege_type = 'EXECUTE')
                                        from pg_proc p where p.proname = :name
                                        """)
                                .param("name", "move_account")
                                .query(Boolean.class)
                                .single())
                .isTrue();
    }

    private UUID tag(UUID household, String name, String color) {
        UUID id = UUID.randomUUID();
        TestHousehold.run(
                household,
                () ->
                        jdbc.sql(
                                        "insert into tags (id, household_id, name, color)"
                                                + " values (:id, :h, :name, :color)")
                                .param("id", id)
                                .param("h", household)
                                .param("name", name)
                                .param("color", color)
                                .update());
        return id;
    }

    private void addTag(String table, UUID transactionId, UUID tagId, String source) {
        // Source only for transaction_tags; the removals table has none.
        boolean applied = source != null;
        jdbc.sql(
                        "insert into "
                                + table
                                + " (transaction_id, tag_id, household_id"
                                + (applied ? ", source" : "")
                                + ") values (:t, :tag, :h"
                                + (applied ? ", '" + source + "'" : "")
                                + ")")
                .param("t", transactionId)
                .param("tag", tagId)
                .param("h", a)
                .update();
    }

    /** "name/color/source" of the transaction's tags, as this household sees them. */
    private java.util.List<String> tagsOf(UUID household, UUID transactionId) {
        return TestHousehold.call(
                household,
                () ->
                        jdbc.sql(
                                        """
                                        select g.name || '/' || g.color || '/' || tt.source
                                        from transaction_tags tt join tags g on g.id = tt.tag_id
                                        where tt.transaction_id = :t
                                          and g.household_id = tt.household_id
                                        order by g.name
                                        """)
                                .param("t", transactionId)
                                .query(String.class)
                                .list());
    }

    private int rows(UUID household, String table) {
        return TestHousehold.call(
                household,
                () -> jdbc.sql("select count(*) from " + table).query(Integer.class).single());
    }

    @Test
    void moveKeepsTagsAsTheTargetHouseholdsOwn() throws Exception {
        UUID moving = cash(a, ann, "Mine");
        UUID stays = cash(a, ann, "Joint");
        UUID moved = transaction(a, moving, OCT_5, "-25.00");
        UUID left = transaction(a, stays, OCT_5, "-10.00");
        UUID trip = tag(a, "Trip", "sky");
        UUID work = tag(a, "Work", "rose");
        UUID unused = tag(a, "Unused", "gold");
        // B already has a Trip tag, in another case and color.
        tag(b, "TRIP", "teal");
        addTag("transaction_tags", moved, trip, "user");
        addTag("transaction_tags", moved, work, "rule");
        addTag("transaction_tags", left, trip, "user");
        addTag("transaction_tag_removals", moved, unused, null);

        move(asAnn, moving, b).andExpect(status().isOk());

        assertThat(tagsOf(b, moved)).containsExactly("TRIP/teal/user", "Work/rose/rule");
        assertThat(tagsOf(a, left)).containsExactly("Trip/sky/user");
        // Nothing crosses: A keeps its tags and its own row, B gets the one tag it lacked.
        assertThat(rows(a, "tags")).isEqualTo(3);
        assertThat(rows(a, "transaction_tags")).isEqualTo(1);
        assertThat(rows(b, "tags")).isEqualTo(2);
        assertThat(rows(b, "transaction_tags")).isEqualTo(2);
        assertThat(rows(a, "transaction_tag_removals")).isZero();
        assertThat(rows(b, "transaction_tag_removals")).isZero();
    }
}
