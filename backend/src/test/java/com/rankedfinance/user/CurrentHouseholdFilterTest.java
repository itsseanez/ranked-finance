package com.rankedfinance.user;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asMember;
import static com.rankedfinance.TestOwner.inHousehold;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.common.HouseholdContext;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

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
    @Autowired JsonMapper json;

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    // Every connection the request borrows carries its household (HouseholdDataSource), so the
    // rest of the chain runs in HouseholdContext, and nothing is left on the thread afterwards.
    @Test
    void theRestOfTheRequestRunsInTheHousehold() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        SecurityContextHolder.getContext()
                .setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(
                                new PersonPrincipal(owner, TestOwner.EMAIL), null, List.of()));
        AtomicReference<Optional<UUID>> seen = new AtomicReference<>();
        try {
            new CurrentHouseholdFilter(users, memberships, json)
                    .doFilter(
                            new MockHttpServletRequest("GET", "/api/v1/accounts"),
                            new MockHttpServletResponse(),
                            (request, response) -> seen.set(HouseholdContext.current()));
        } finally {
            SecurityContextHolder.clearContext();
        }

        assertThat(seen.get()).contains(household);
        assertThat(HouseholdContext.current()).isEmpty();
    }

    @Test
    void roleChangeTakesEffectOnNextRequest() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID pat = TestOwner.createPerson(jdbc, EMAIL, "Pat");
        memberships.add(household, pat, Role.MEMBER);
        MockHttpSession session = new MockHttpSession();
        CurrentHouseholdFilter.remember(session, pat, household);

        // An empty body: past the URL rules, a member gets 400; a guest never gets that far.
        addAccount(session, pat).andExpect(status().isBadRequest());

        memberships.setRole(household, pat, Role.GUEST);
        addAccount(session, pat)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("forbidden"));

        memberships.setRole(household, pat, Role.ADMIN);
        addAccount(session, pat).andExpect(status().isBadRequest());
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
        UUID id = TestOwner.createWithoutHousehold(users);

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

    // The session remembers a household for the person who used it. Someone else signing in on
    // the same browser session must not inherit it (they'd get 403 or, worse, its data).
    @Test
    void anotherPersonOnTheSameSessionGetsTheirOwnHousehold() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID pat = TestOwner.createPerson(jdbc, EMAIL, "Pat");
        UUID patsOwn = TestOwner.householdOf(jdbc, pat);
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/api/v1/me").session(session).with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.household.id").value(household.toString()));

        mvc.perform(get("/api/v1/me").session(session).with(asAdmin(pat, EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.household.id").value(patsOwn.toString()));
        assertThat(users.currentHouseholdId(pat)).contains(patsOwn);
    }

    // After a removal, the household the person last chose (in another tab, say) wins over the
    // oldest one, as long as they're still in it.
    @Test
    void fallbackPrefersTheLastUsedHousehold() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID removedFrom = TestOwner.householdOf(jdbc, owner);
        UUID sam = TestOwner.createPerson(jdbc, "sam@example.com", "Sam");
        UUID lastUsed = TestOwner.householdOf(jdbc, sam);
        UUID pat = TestOwner.createPerson(jdbc, EMAIL, "Pat");
        UUID oldest = TestOwner.householdOf(jdbc, pat);
        memberships.add(removedFrom, pat, Role.MEMBER);
        memberships.add(lastUsed, pat, Role.MEMBER);
        MockHttpSession session = new MockHttpSession();
        CurrentHouseholdFilter.remember(session, pat, removedFrom);
        users.setCurrentHousehold(pat, lastUsed);

        memberships.remove(removedFrom, pat);

        mvc.perform(get("/api/v1/accounts").session(session).with(asMember(pat, EMAIL)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("household_access_ended"));
        assertThat(users.currentHouseholdId(pat)).contains(lastUsed);
        assertThat(lastUsed).isNotEqualTo(oldest);
        mvc.perform(get("/api/v1/me").session(session).with(asMember(pat, EMAIL)))
                .andExpect(jsonPath("$.household.id").value(lastUsed.toString()));
    }

    private ResultActions addAccount(MockHttpSession session, UUID id) throws Exception {
        // The principal says admin; the database's role is what counts.
        return mvc.perform(
                post("/api/v1/accounts/manual")
                        .session(session)
                        .with(asAdmin(id, EMAIL))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"));
    }
}
