package com.rankedfinance.categories;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asGuest;
import static com.rankedfinance.TestOwner.asMember;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.common.Visibility;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TagControllerTest {

    private static final YearMonth NOV = YearMonth.of(2026, 11);

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired AccountRepository accounts;
    @Autowired CategoryRepository categories;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired MembershipRepository memberships;
    @Autowired TagRepository tags;

    UUID household;
    UUID shared;
    UUID membersPrivate;
    RequestPostProcessor admin;
    RequestPostProcessor member;
    RequestPostProcessor guest;

    @BeforeEach
    void setUp() {
        UUID adminId = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, adminId);
        TestHousehold.enter(household);
        UUID memberId = TestOwner.addMember(jdbc, household, "member@example.com", "Member");
        UUID guestId = TestOwner.addMember(jdbc, household, "guest@example.com", "Guest");
        memberships.setRole(household, guestId, Role.GUEST);
        admin = asAdmin(adminId, TestOwner.EMAIL);
        member = asMember(memberId, "member@example.com");
        guest = asGuest(guestId, "guest@example.com");
        shared = account(adminId, Visibility.SHARED);
        membersPrivate = account(memberId, Visibility.PRIVATE);
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID account(UUID owner, String visibility) {
        return accounts.insertManual(
                household,
                owner,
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
                          currency, pending, description, merchant, merchant_key, category_id,
                          category_source)
                        values (:id, :h, :a, :date, :amount, 'USD', false, :d, :key, :key, :c,
                          'provider')
                        """)
                .param("id", id)
                .param("h", household)
                .param("a", accountId)
                .param("date", LocalDate.of(2026, 11, 3))
                .param("amount", new BigDecimal("-5.00"))
                // Nothing left once the noise is stripped, so no merchant key.
                .param("d", merchantKey == null ? "123" : merchantKey)
                .param("key", merchantKey)
                .param("c", categories.findByKey("food.groceries").orElseThrow().id())
                .update();
        return id;
    }

    private ResultActions send(
            RequestPostProcessor who, MockHttpServletRequestBuilder request, String json)
            throws Exception {
        return mvc.perform(
                request.with(who)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json));
    }

    private UUID create(String name) throws Exception {
        String body =
                send(admin, post("/api/v1/tags"), "{\"name\":\"" + name + "\"}")
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }

    private static String ids(UUID... ids) {
        return java.util.Arrays.stream(ids)
                .map(id -> "\"" + id + "\"")
                .collect(Collectors.joining(",", "[", "]"));
    }

    private ResultActions setTags(
            RequestPostProcessor who, UUID transaction, boolean always, UUID... tagIds)
            throws Exception {
        return send(
                who,
                put("/api/v1/transactions/" + transaction + "/tags"),
                "{\"tagIds\":" + ids(tagIds) + ",\"alwaysForMerchant\":" + always + "}");
    }

    private ResultActions bulk(RequestPostProcessor who, String transactions, UUID add, UUID remove)
            throws Exception {
        return send(
                who,
                post("/api/v1/transactions/tags"),
                "{\"transactionIds\":"
                        + transactions
                        + (add == null ? "" : ",\"addTagIds\":" + ids(add))
                        + (remove == null ? "" : ",\"removeTagIds\":" + ids(remove))
                        + "}");
    }

    private List<String> on(UUID transaction) {
        return tags
                .tagsByTransactions(household, List.of(transaction))
                .getOrDefault(transaction, List.of())
                .stream()
                .map(TagChip::name)
                .toList();
    }

    @Test
    void createListRenameRecolorDelete() throws Exception {
        send(admin, post("/api/v1/tags"), "{\"name\":\"  Trip  \",\"color\":\"teal\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Trip"))
                .andExpect(jsonPath("$.color").value("teal"))
                .andExpect(jsonPath("$.transactionCount").value(0));
        // With no color, the palette's first unused one.
        UUID art = create("Art");
        mvc.perform(get("/api/v1/tags").with(member))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Art"))
                .andExpect(jsonPath("$[0].color").value("slate"))
                .andExpect(jsonPath("$[1].name").value("Trip"));

        send(admin, patch("/api/v1/tags/" + art), "{\"color\":\"rose\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Art"))
                .andExpect(jsonPath("$.color").value("rose"));
        send(admin, patch("/api/v1/tags/" + art), "{\"name\":\"ART\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("ART"));

        mvc.perform(delete("/api/v1/tags/" + art).with(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/tags/" + art).with(admin).with(csrf()))
                .andExpect(status().isNotFound());
        send(admin, patch("/api/v1/tags/" + art), "{\"name\":\"x\"}")
                .andExpect(status().isNotFound());
    }

    @Test
    void badNamesAndColorsAreRefused() throws Exception {
        UUID trip = create("Trip");
        UUID art = create("Art");
        send(admin, post("/api/v1/tags"), "{\"name\":\"TRIP\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("conflict"));
        send(admin, patch("/api/v1/tags/" + art), "{\"name\":\"trip\"}")
                .andExpect(status().isConflict());
        for (String name : List.of("", "   ", "x".repeat(51))) {
            send(admin, post("/api/v1/tags"), "{\"name\":\"" + name + "\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("name"));
        }
        send(admin, post("/api/v1/tags"), "{\"name\":\"New\",\"color\":\"#ff0000\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("color"));
        send(admin, patch("/api/v1/tags/" + trip), "{}").andExpect(status().isBadRequest());
    }

    @Test
    void mergeGivesTheTargetEverything() throws Exception {
        UUID from = create("From");
        UUID into = create("Into");
        UUID row = add(shared, "SHOP");
        setTags(admin, row, false, from).andExpect(status().isOk());

        send(admin, post("/api/v1/tags/" + from + "/merge"), "{\"targetTagId\":\"" + from + "\"}")
                .andExpect(status().isBadRequest());
        send(admin, post("/api/v1/tags/" + from + "/merge"), "{}")
                .andExpect(status().isBadRequest());
        UUID missing = UUID.randomUUID();
        send(
                        admin,
                        post("/api/v1/tags/" + from + "/merge"),
                        "{\"targetTagId\":\"" + missing + "\"}")
                .andExpect(status().isNotFound());
        send(
                        admin,
                        post("/api/v1/tags/" + missing + "/merge"),
                        "{\"targetTagId\":\"" + into + "\"}")
                .andExpect(status().isNotFound());

        send(admin, post("/api/v1/tags/" + from + "/merge"), "{\"targetTagId\":\"" + into + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(into.toString()))
                .andExpect(jsonPath("$.transactionCount").value(1));
        assertThat(on(row)).containsExactly("Into");
        assertThat(tags.findAllIds(household)).containsExactly(into);
    }

    @Test
    void taggingReturnsTheRowAndChangesNoTotal() throws Exception {
        UUID trip = create("Trip");
        UUID row = add(shared, "SHOP");
        monthlyTotals.recompute(household, Set.of(NOV));
        var before = monthlyTotals.forMonth(household, NOV);

        setTags(admin, row, true, trip)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(row.toString()))
                .andExpect(jsonPath("$.categoryKey").value("food.groceries"))
                .andExpect(jsonPath("$.categorySource").value("PROVIDER"))
                .andExpect(jsonPath("$.tags[0].name").value("Trip"));
        monthlyTotals.recompute(household, Set.of(NOV));

        assertThat(monthlyTotals.forMonth(household, NOV)).isEqualTo(before);
        assertThat(categoryOf(row)).isEqualTo("food.groceries/provider");

        setTags(admin, row, false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags.length()").value(0));
    }

    private String categoryOf(UUID id) {
        return jdbc.sql(
                        "select c.key || '/' || t.category_source from transactions t"
                                + " join categories c on c.id = t.category_id where t.id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    @Test
    void someoneElsesPrivateTransactionIs404() throws Exception {
        UUID trip = create("Trip");
        UUID theirs = add(membersPrivate, "SECRET");
        UUID ours = add(shared, "SHOP");

        setTags(admin, theirs, false, trip).andExpect(status().isNotFound());
        // One hidden row refuses the whole request.
        bulk(admin, ids(ours, theirs), trip, null).andExpect(status().isNotFound());
        assertThat(on(ours)).isEmpty();
        assertThat(on(theirs)).isEmpty();

        setTags(member, theirs, false, trip).andExpect(status().isOk());
        mvc.perform(get("/api/v1/tags").with(admin))
                .andExpect(jsonPath("$[0].transactionCount").value(0));
        mvc.perform(get("/api/v1/tags").with(member))
                .andExpect(jsonPath("$[0].transactionCount").value(1));
    }

    @Test
    void alwaysForMerchantTagsPastRowsButNotHandRemovedOnes() throws Exception {
        UUID trip = create("Trip");
        UUID first = add(shared, "SHOP");
        UUID past = add(shared, "SHOP");
        UUID theirs = add(membersPrivate, "SHOP");
        UUID takenOff = add(shared, "SHOP");
        UUID other = add(shared, "OTHER");
        setTags(admin, takenOff, false, trip).andExpect(status().isOk());
        setTags(admin, takenOff, false).andExpect(status().isOk());

        setTags(admin, first, true, trip).andExpect(status().isOk());

        assertThat(on(first)).containsExactly("Trip");
        assertThat(on(past)).containsExactly("Trip");
        assertThat(on(theirs)).containsExactly("Trip");
        assertThat(on(takenOff)).isEmpty();
        assertThat(on(other)).isEmpty();
        assertThat(
                        jdbc.sql(
                                        "select pattern, category_id from category_rules"
                                                + " where household_id = :h")
                                .param("h", household)
                                .query()
                                .listOfRows())
                .singleElement()
                .satisfies(
                        r -> {
                            assertThat(r.get("pattern")).isEqualTo("SHOP");
                            assertThat(r.get("category_id")).isNull();
                        });

        // Nothing to always add, and no merchant to always add it for.
        setTags(admin, first, true)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("tagIds"));
        setTags(admin, add(shared, ""), true, trip)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("alwaysForMerchant"));
    }

    @Test
    void bulkAddsAndRemovesAndChecksItsInput() throws Exception {
        UUID trip = create("Trip");
        UUID art = create("Art");
        UUID one = add(shared, "SHOP");
        UUID two = add(shared, "OTHER");
        bulk(admin, ids(one, two), trip, null).andExpect(status().isNoContent());
        bulk(admin, ids(one, two), art, trip).andExpect(status().isNoContent());
        assertThat(on(one)).containsExactly("Art");
        assertThat(on(two)).containsExactly("Art");

        String tooMany =
                IntStream.range(0, 501)
                        .mapToObj(i -> "\"" + UUID.randomUUID() + "\"")
                        .collect(Collectors.joining(",", "[", "]"));
        for (var bad :
                Map.of(
                                "[]",
                                "transactionIds",
                                tooMany,
                                "transactionIds",
                                "[null]",
                                "transactionIds")
                        .entrySet()) {
            bulk(admin, bad.getKey(), trip, null)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value(bad.getValue()));
        }
        bulk(admin, ids(one), null, null).andExpect(status().isBadRequest());
        bulk(admin, ids(one), trip, trip).andExpect(status().isBadRequest());
        bulk(admin, ids(one), UUID.randomUUID(), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("addTagIds"));
        bulk(admin, ids(UUID.randomUUID()), trip, null).andExpect(status().isNotFound());
        setTags(admin, one, false, UUID.randomUUID())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("tagIds"));
    }

    @Test
    void theAccountListFiltersByTag() throws Exception {
        UUID trip = create("Trip");
        UUID tagged = add(shared, "SHOP");
        UUID plain = add(shared, "SHOP");
        setTags(admin, tagged, false, trip).andExpect(status().isOk());
        String list = "/api/v1/accounts/" + shared + "/transactions";

        mvc.perform(get(list).param("tagId", trip.toString()).with(guest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].tags[0].name").value("Trip"));
        mvc.perform(get(list).param("untagged", "true").with(admin))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(plain.toString()));
        for (String bad : List.of("nope", UUID.randomUUID().toString())) {
            mvc.perform(get(list).param("tagId", bad).with(admin))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("validation_failed"))
                    .andExpect(jsonPath("$.errors[0].field").value("tagId"));
        }
    }

    /** Every change a tag endpoint can make, with input that would otherwise work. */
    private List<MockHttpServletRequestBuilder> changes(UUID tag, UUID other, UUID row) {
        return List.of(
                post("/api/v1/tags").content("{\"name\":\"New\"}"),
                patch("/api/v1/tags/" + tag).content("{\"name\":\"New\"}"),
                delete("/api/v1/tags/" + tag),
                post("/api/v1/tags/" + tag + "/merge")
                        .content("{\"targetTagId\":\"" + other + "\"}"),
                put("/api/v1/transactions/" + row + "/tags")
                        .content("{\"tagIds\":" + ids(tag) + "}"),
                post("/api/v1/transactions/tags")
                        .content(
                                "{\"transactionIds\":"
                                        + ids(row)
                                        + ",\"addTagIds\":"
                                        + ids(tag)
                                        + "}"));
    }

    @Test
    void guestsReadButNeverChange() throws Exception {
        UUID trip = create("Trip");
        UUID art = create("Art");
        UUID row = add(shared, "SHOP");
        mvc.perform(get("/api/v1/tags").with(guest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        for (var change : changes(trip, art, row)) {
            mvc.perform(change.contentType(MediaType.APPLICATION_JSON).with(guest).with(csrf()))
                    .andExpect(status().isForbidden());
        }
        assertThat(tags.findAllIds(household)).containsExactlyInAnyOrder(trip, art);
        assertThat(on(row)).isEmpty();
    }

    @Test
    void signedOutIs401() throws Exception {
        mvc.perform(get("/api/v1/tags")).andExpect(status().isUnauthorized());
        for (var change : changes(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())) {
            mvc.perform(change.contentType(MediaType.APPLICATION_JSON).with(csrf()))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void anotherHouseholdsTagDoesNotExist() throws Exception {
        UUID stranger = TestOwner.createPerson(jdbc, "other@example.com", "Stranger");
        UUID elsewhere = TestOwner.householdOf(jdbc, stranger);
        UUID theirs = TestHousehold.call(elsewhere, () -> tags.create(elsewhere, "Theirs", "sky"));
        UUID row = add(shared, "SHOP");

        mvc.perform(get("/api/v1/tags").with(admin)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/reports/tags/" + theirs).with(admin))
                .andExpect(status().isNotFound());
        setTags(admin, row, false, theirs).andExpect(status().isBadRequest());
        mvc.perform(delete("/api/v1/tags/" + theirs).with(admin).with(csrf()))
                .andExpect(status().isNotFound());
    }
}
