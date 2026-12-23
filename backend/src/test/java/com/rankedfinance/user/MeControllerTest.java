package com.rankedfinance.user;

import static com.rankedfinance.TestOwner.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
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
import org.springframework.test.web.servlet.MockMvc;

// Checks /api/v1/me end to end, signing in through first-run setup since there's no login screen
// yet.
@SpringBootTest(properties = "app.setup.code=test-setup-code-0123456789")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MeControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbcClient;
    @Autowired UserRepository users;
    @Autowired MembershipRepository memberships;

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbcClient);
    }

    // Setup creates the owner row. A setup session can't use the app (ADR 0013), and a real passkey
    // sign-in can't run in MockMvc, so the request is made as the signed-in owner.
    @Test
    void returnsTheSignedInOwner() throws Exception {
        mvc.perform(
                        post("/api/v1/setup")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"code\":\"test-setup-code-0123456789\"}"))
                .andExpect(status().isNoContent());

        User owner = users.findByEmail(TestOwner.EMAIL).orElseThrow();

        mvc.perform(get("/api/v1/me").with(asAdmin(owner.id(), owner.email())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(owner.id().toString()))
                .andExpect(jsonPath("$.displayName").value("Owner"))
                .andExpect(jsonPath("$.email").value("owner@example.com"))
                // Not set until the browser sends it after first sign-in.
                .andExpect(jsonPath("$.timeZone").isEmpty())
                // One 7% estimate for everyone (Dec 22, 2026): there is no view to report.
                .andExpect(jsonPath("$.estimateView").doesNotExist());
    }

    // design.md: the time zone is set from the browser at first sign-in. It decides which day a
    // balance belongs to, so a West Coast evening must not land on tomorrow.
    @Test
    void setsTheTimeZoneFromTheBrowser() throws Exception {
        UUID id = TestOwner.create(jdbcClient);

        mvc.perform(
                        put("/api/v1/me/time-zone")
                                .with(asAdmin(id, TestOwner.EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"timeZone\":\"America/Los_Angeles\"}"))
                .andExpect(status().isNoContent());

        assertThat(users.timeZone(id)).isEqualTo(ZoneId.of("America/Los_Angeles"));
    }

    @Test
    void anUnknownTimeZoneIsAValidationError() throws Exception {
        UUID id = TestOwner.create(jdbcClient);

        for (String zone : new String[] {"Mars/Olympus", "", "+99:00"}) {
            mvc.perform(
                            put("/api/v1/me/time-zone")
                                    .with(asAdmin(id, TestOwner.EMAIL))
                                    .with(csrf())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"timeZone\":\"" + zone + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("validation_failed"))
                    .andExpect(jsonPath("$.errors[0].field").value("timeZone"));
        }
        mvc.perform(
                        put("/api/v1/me/time-zone")
                                .with(asAdmin(id, TestOwner.EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("timeZone"));

        assertThat(users.timeZone(id)).isEqualTo(ZoneId.of("America/New_York"));
    }

    // The switcher lists every household with the person's role in each (spec, The household).
    @Test
    void meListsHouseholdsAndRole() throws Exception {
        UUID id = TestOwner.create(jdbcClient);
        UUID own = TestOwner.householdOf(jdbcClient, id);
        UUID other = TestOwner.createPerson(jdbcClient, "sam@example.com", "Sam");
        UUID sams = TestOwner.householdOf(jdbcClient, other);
        memberships.add(sams, id, Role.GUEST);

        mvc.perform(get("/api/v1/me").with(asAdmin(id, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.household.id").value(own.toString()))
                .andExpect(jsonPath("$.household.name").value("Owner's household"))
                .andExpect(jsonPath("$.role").value("admin"))
                .andExpect(jsonPath("$.households.length()").value(2))
                .andExpect(jsonPath("$.households[0].id").value(own.toString()))
                .andExpect(jsonPath("$.households[0].role").value("admin"))
                .andExpect(jsonPath("$.households[1].id").value(sams.toString()))
                .andExpect(jsonPath("$.households[1].name").value("Sam's household"))
                .andExpect(jsonPath("$.households[1].role").value("guest"));
        mvc.perform(
                        get("/api/v1/me")
                                .with(asAdmin(id, TestOwner.EMAIL))
                                .with(TestOwner.inHousehold(sams)))
                .andExpect(jsonPath("$.household.id").value(sams.toString()))
                .andExpect(jsonPath("$.role").value("guest"));
    }
}
