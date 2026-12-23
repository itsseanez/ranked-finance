package com.rankedfinance.households;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asGuest;
import static com.rankedfinance.TestOwner.asMember;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.Household;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class HouseholdControllerTest {

    private static final String EMAIL = "pat@example.com";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired MembershipRepository memberships;
    @Autowired HouseholdRepository households;
    @Autowired JsonMapper json;

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void switchingMovesTheSessionAndTheLastUsedHousehold() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID pat = TestOwner.createPerson(jdbc, EMAIL, "Pat");
        memberships.add(household, pat, Role.MEMBER);
        MockHttpSession session = new MockHttpSession();

        switchTo(session, pat, household).andExpect(status().isNoContent());

        assertThat(users.currentHouseholdId(pat)).contains(household);
        mvc.perform(get("/api/v1/me").session(session).with(asAdmin(pat, EMAIL)))
                .andExpect(jsonPath("$.household.id").value(household.toString()))
                .andExpect(jsonPath("$.role").value("member"));
    }

    @Test
    void switchingToAHouseholdYouAreNotInIs403() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID pat = TestOwner.createPerson(jdbc, EMAIL, "Pat");
        UUID patsOwn = TestOwner.householdOf(jdbc, pat);
        MockHttpSession session = new MockHttpSession();

        switchTo(session, pat, household)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("forbidden"));
        switchTo(session, pat, UUID.randomUUID()).andExpect(status().isForbidden());

        assertThat(users.currentHouseholdId(pat)).contains(patsOwn);
        mvc.perform(get("/api/v1/me").session(session).with(asAdmin(pat, EMAIL)))
                .andExpect(jsonPath("$.household.id").value(patsOwn.toString()));
    }

    // Anyone signed in can create one, a guest included (spec, The household).
    @Test
    void createHouseholdMakesYouAdminAndCurrent() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID pat = TestOwner.createPerson(jdbc, EMAIL, "Pat");
        memberships.add(household, pat, Role.GUEST);
        memberships.remove(TestOwner.householdOf(jdbc, pat), pat);
        users.setCurrentHousehold(pat, household);
        MockHttpSession session = new MockHttpSession();

        MvcResult result =
                mvc.perform(
                                post("/api/v1/households")
                                        .session(session)
                                        .with(asGuest(pat, EMAIL))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {"name":"The Lake House","homeCurrency":"CAD",
                                                 "timeZone":"America/Toronto"}
                                                """))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.name").value("The Lake House"))
                        .andReturn();
        UUID created =
                UUID.fromString(
                        json.readTree(result.getResponse().getContentAsString())
                                .get("id")
                                .asString());

        Household saved = households.find(created).orElseThrow();
        assertThat(saved.homeCurrency()).isEqualTo("CAD");
        assertThat(saved.timeZone()).isEqualTo(ZoneId.of("America/Toronto"));
        assertThat(memberships.role(created, pat)).contains(Role.ADMIN);
        assertThat(users.currentHouseholdId(pat)).contains(created);
        mvc.perform(get("/api/v1/me").session(session).with(asGuest(pat, EMAIL)))
                .andExpect(jsonPath("$.household.id").value(created.toString()))
                .andExpect(jsonPath("$.role").value("admin"))
                .andExpect(jsonPath("$.households.length()").value(2));
    }

    // A person with no household sees only "Create a household" (spec).
    @Test
    void personWithNoHouseholdCanCreateOne() throws Exception {
        UUID id = TestOwner.createWithoutHousehold(users);

        mvc.perform(
                        post("/api/v1/households")
                                .with(asAdmin(id, TestOwner.EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"name":"Home","homeCurrency":"USD",
                                         "timeZone":"America/Denver"}
                                        """))
                .andExpect(status().isCreated());

        assertThat(memberships.householdsOf(id)).hasSize(1);
    }

    @Test
    void createHouseholdValidatesItsFields() throws Exception {
        UUID id = TestOwner.create(jdbc);

        for (String[] bad :
                new String[][] {
                    {"name", "{\"name\":\" \",\"homeCurrency\":\"USD\",\"timeZone\":\"UTC\"}"},
                    {
                        "homeCurrency",
                        "{\"name\":\"H\",\"homeCurrency\":\"EUR\",\"timeZone\":\"UTC\"}"
                    },
                    {"timeZone", "{\"name\":\"H\",\"homeCurrency\":\"USD\",\"timeZone\":\"Mars\"}"}
                }) {
            mvc.perform(
                            post("/api/v1/households")
                                    .with(asAdmin(id, TestOwner.EMAIL))
                                    .with(csrf())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(bad[1]))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value(bad[0]));
        }
        assertThat(memberships.householdsOf(id)).hasSize(1);
    }

    // Anyone in the household sees it and its people (spec, Roles).
    @Test
    void householdListsItsPeople() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        households.rename(household, "The Lake House");
        households.setTimeZone(household, "America/Toronto");
        UUID pat = TestOwner.addMember(jdbc, household, EMAIL, "Pat");
        memberships.setRole(household, pat, Role.GUEST);

        mvc.perform(get("/api/v1/household").with(asGuest(pat, EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(household.toString()))
                .andExpect(jsonPath("$.name").value("The Lake House"))
                .andExpect(jsonPath("$.timeZone").value("America/Toronto"))
                .andExpect(jsonPath("$.homeCurrency").value("USD"))
                .andExpect(jsonPath("$.people.length()").value(2))
                .andExpect(jsonPath("$.people[0].id").value(owner.toString()))
                .andExpect(jsonPath("$.people[0].displayName").value("Owner"))
                .andExpect(jsonPath("$.people[0].role").value("admin"))
                .andExpect(jsonPath("$.people[0].you").value(false))
                .andExpect(jsonPath("$.people[1].id").value(pat.toString()))
                .andExpect(jsonPath("$.people[1].role").value("guest"))
                .andExpect(jsonPath("$.people[1].you").value(true))
                // No emails: the household sees names.
                .andExpect(jsonPath("$.people[0].email").doesNotExist());
    }

    @Test
    void adminRenamesAndSetsTheTimeZone() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);

        mvc.perform(
                        patch("/api/v1/household")
                                .with(asAdmin(owner, TestOwner.EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"name\":\"  The Lake House \",\"timeZone\":\"America/Denver\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("The Lake House"))
                .andExpect(jsonPath("$.timeZone").value("America/Denver"));
        // Either alone; the other stays.
        mvc.perform(
                        patch("/api/v1/household")
                                .with(asAdmin(owner, TestOwner.EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Home\"}"))
                .andExpect(status().isOk());

        Household saved = households.find(household).orElseThrow();
        assertThat(saved.name()).isEqualTo("Home");
        assertThat(saved.timeZone()).isEqualTo(ZoneId.of("America/Denver"));
        for (String[] bad :
                new String[][] {
                    {"name", "{\"name\":\" \"}"},
                    {"name", "{\"name\":\"" + "x".repeat(101) + "\"}"},
                    {"timeZone", "{\"timeZone\":\"Mars\"}"}
                }) {
            mvc.perform(
                            patch("/api/v1/household")
                                    .with(asAdmin(owner, TestOwner.EMAIL))
                                    .with(csrf())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(bad[1]))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value(bad[0]));
        }
        assertThat(households.find(household).orElseThrow().name()).isEqualTo("Home");
    }

    @Test
    void onlyAnAdminChangesTheSettings() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID pat = TestOwner.addMember(jdbc, household, EMAIL, "Pat");

        mvc.perform(
                        patch("/api/v1/household")
                                .with(asMember(pat, EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Mine now\"}"))
                .andExpect(status().isForbidden());

        assertThat(households.find(household).orElseThrow().name()).isEqualTo("Owner's household");
    }

    // The household's settings, its people's roles, removing someone, and deleting it are the
    // admin's (spec, Roles): a member or a guest gets 403 and nothing changes.
    @Test
    void householdAndPeopleWritesAreAdminOnly() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID pat = TestOwner.addMember(jdbc, household, EMAIL, "Pat");
        UUID gil = TestOwner.addMember(jdbc, household, "gil@example.com", "Gil");
        memberships.setRole(household, gil, Role.GUEST);

        for (var notAdmin :
                java.util.List.of(asMember(pat, EMAIL), asGuest(gil, "gil@example.com"))) {
            for (var request :
                    java.util.List.of(
                            patch("/api/v1/household").content("{\"name\":\"Mine now\"}"),
                            delete("/api/v1/household")
                                    .content("{\"confirmName\":\"Owner's household\"}"),
                            patch("/api/v1/household/people/" + owner)
                                    .content("{\"role\":\"guest\"}"),
                            delete("/api/v1/household/people/" + owner))) {
                mvc.perform(
                                request.with(notAdmin)
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON))
                        .andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.error").value("forbidden"));
            }
        }

        assertThat(households.find(household).orElseThrow().name()).isEqualTo("Owner's household");
        assertThat(memberships.role(household, owner)).contains(Role.ADMIN);
        assertThat(memberships.role(household, pat)).contains(Role.MEMBER);
        assertThat(memberships.role(household, gil)).contains(Role.GUEST);
    }

    @Test
    void homeCurrencyIsNotEditable() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);

        mvc.perform(
                        patch("/api/v1/household")
                                .with(asAdmin(owner, TestOwner.EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Home\",\"homeCurrency\":\"CAD\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("homeCurrency"));

        Household saved = households.find(household).orElseThrow();
        assertThat(saved.homeCurrency()).isEqualTo("USD");
        assertThat(saved.name()).isEqualTo("Owner's household");
    }

    private org.springframework.test.web.servlet.ResultActions switchTo(
            MockHttpSession session, UUID person, UUID household) throws Exception {
        return mvc.perform(
                post("/api/v1/households/current")
                        .session(session)
                        .with(asAdmin(person, EMAIL))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"householdId\":\"" + household + "\"}"));
    }
}
