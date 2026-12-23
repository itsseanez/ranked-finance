package com.rankedfinance.user;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asMember;
import static com.rankedfinance.TestOwner.inHousehold;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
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
import org.springframework.test.web.servlet.ResultActions;

// Role and membership are read from the database on every request (spec, Roles), so a removal or
// role change takes effect on the person's next request, in a tab that's still open.
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CurrentHouseholdFilterTest {

    private static final String EMAIL = "pat@example.com";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired MembershipRepository memberships;

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void roleChangeTakesEffectOnNextRequest() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID pat = TestOwner.createPerson(jdbc, EMAIL, "Pat");
        memberships.add(household, pat, Role.MEMBER);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("householdId", household);

        setTimeZone(session, pat).andExpect(status().isNoContent());

        memberships.setRole(household, pat, Role.GUEST);
        setTimeZone(session, pat)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("forbidden"));

        memberships.setRole(household, pat, Role.ADMIN);
        setTimeZone(session, pat).andExpect(status().isNoContent());
    }

    // Review focus 3: a removed person's open tab must not reach the household. They get 403 once,
    // and the session moves to another of their households, then to none.
    @Test
    void removedPersonGets403ThenFallsBack() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID pat = TestOwner.createPerson(jdbc, EMAIL, "Pat");
        UUID patsOwn = TestOwner.householdOf(jdbc, pat);
        memberships.add(household, pat, Role.MEMBER);
        users.setCurrentHousehold(pat, household);
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/api/v1/accounts").session(session).with(asMember(pat, EMAIL)))
                .andExpect(status().isOk());

        memberships.remove(household, pat);

        mvc.perform(get("/api/v1/accounts").session(session).with(asMember(pat, EMAIL)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.error").value("household_access_ended"));
        assertThat(users.currentHouseholdId(pat)).contains(patsOwn);
        mvc.perform(get("/api/v1/me").session(session).with(asMember(pat, EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.household.id").value(patsOwn.toString()))
                .andExpect(jsonPath("$.role").value("admin"));

        memberships.remove(patsOwn, pat);

        mvc.perform(get("/api/v1/accounts").session(session).with(asMember(pat, EMAIL)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("household_access_ended"));
        assertThat(users.currentHouseholdId(pat)).isEmpty();
        mvc.perform(get("/api/v1/accounts").session(session).with(asMember(pat, EMAIL)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("no_household"));
    }

    // A person left or removed from every household can still sign in and create one (spec).
    @Test
    void personWithNoHouseholdGetsNoHouseholdOnOtherEndpoints() throws Exception {
        UUID id = TestOwner.create(users);

        mvc.perform(get("/api/v1/accounts").with(asAdmin(id, TestOwner.EMAIL)))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.error").value("no_household"));
        mvc.perform(get("/api/v1/me").with(asAdmin(id, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.household").isEmpty())
                .andExpect(jsonPath("$.role").isEmpty())
                .andExpect(jsonPath("$.households").isEmpty());
    }

    // R2: 401 only when the person's row is gone.
    @Test
    void deletedPersonGets401() throws Exception {
        mvc.perform(get("/api/v1/me").with(asAdmin(UUID.randomUUID(), "gone@example.com")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthenticated"));
    }

    // A session that remembers a household the person was never in can't reach it either.
    @Test
    void sessionHouseholdTheyAreNotInIsRefused() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID pat = TestOwner.createPerson(jdbc, EMAIL, "Pat");

        mvc.perform(get("/api/v1/accounts").with(asAdmin(pat, EMAIL)).with(inHousehold(household)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("household_access_ended"));
    }

    private ResultActions setTimeZone(MockHttpSession session, UUID id) throws Exception {
        // The principal says admin; the database's role is what counts.
        return mvc.perform(
                put("/api/v1/me/time-zone")
                        .session(session)
                        .with(asAdmin(id, EMAIL))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"timeZone\":\"America/Chicago\"}"));
    }
}
