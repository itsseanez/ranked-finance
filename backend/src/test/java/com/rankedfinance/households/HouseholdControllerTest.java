package com.rankedfinance.households;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asGuest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
