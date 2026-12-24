package com.rankedfinance.user;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asGuest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import java.util.UUID;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * About you (spec, About you): each person's birth year, sex, and living situation, visible only to
 * its owner. A full app with MockMvc, like the other controller tests, so the URL rules and the
 * signed-in person are real. The clock is frozen in 2026.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class})
class AboutYouControllerTest {

    private static final String PAT = "pat@example.com";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired MembershipRepository memberships;
    @Autowired AboutYouService aboutYou;

    UUID owner;
    UUID household;
    UUID pat;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        pat = TestOwner.addMember(jdbc, household, PAT, "Pat");
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private ResultActions putAbout(RequestPostProcessor who, String body) throws Exception {
        return mvc.perform(
                put("/api/v1/me/about")
                        .with(who)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    @Test
    void aboutYouRoundTrip() throws Exception {
        mvc.perform(get("/api/v1/me/about").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.birthYear").isEmpty())
                .andExpect(jsonPath("$.sex").isEmpty())
                .andExpect(jsonPath("$.livingSituation").isEmpty());

        putAbout(
                        asAdmin(owner, TestOwner.EMAIL),
                        "{\"birthYear\":1988,\"sex\":\"female\",\"livingSituation\":\"partner\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.birthYear").value(1988))
                .andExpect(jsonPath("$.sex").value("female"))
                .andExpect(jsonPath("$.livingSituation").value("partner"));

        mvc.perform(get("/api/v1/me/about").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.birthYear").value(1988))
                .andExpect(jsonPath("$.sex").value("female"))
                .andExpect(jsonPath("$.livingSituation").value("partner"));
        // The public API the peers package reads.
        assertThat(aboutYou.forUser(owner)).isEqualTo(new AboutYou(1988, "female", "partner"));
        // A PUT replaces the whole thing: a field left out is cleared.
        putAbout(asAdmin(owner, TestOwner.EMAIL), "{\"birthYear\":1990}")
                .andExpect(status().isOk());
        assertThat(aboutYou.forUser(owner)).isEqualTo(new AboutYou(1990, null, null));
    }

    @Test
    void aboutYouRejectsFutureBirthYear() throws Exception {
        putAbout(asAdmin(owner, TestOwner.EMAIL), "{\"birthYear\":1980}")
                .andExpect(status().isOk());

        for (int year : new int[] {2027, 1899}) {
            putAbout(asAdmin(owner, TestOwner.EMAIL), "{\"birthYear\":" + year + "}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("validation_failed"))
                    .andExpect(jsonPath("$.errors[0].field").value("birthYear"));
        }
        // This year (the frozen clock's) and 1900 are the bounds.
        putAbout(asAdmin(owner, TestOwner.EMAIL), "{\"birthYear\":2026}")
                .andExpect(status().isOk());
        putAbout(asAdmin(owner, TestOwner.EMAIL), "{\"birthYear\":1900}")
                .andExpect(status().isOk());
        assertThat(aboutYou.forUser(owner).birthYear()).isEqualTo(1900);
    }

    @Test
    void aboutYouRejectsUnknownValues() throws Exception {
        for (String[] bad :
                new String[][] {
                    {"sex", "{\"sex\":\"other\"}"},
                    {"livingSituation", "{\"livingSituation\":\"married\"}"}
                }) {
            putAbout(asAdmin(owner, TestOwner.EMAIL), bad[1])
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value(bad[0]));
        }
    }

    // Prefer not to say is a null sex.
    @Test
    void aboutYouAcceptsPreferNotToSay() throws Exception {
        putAbout(
                        asAdmin(owner, TestOwner.EMAIL),
                        "{\"birthYear\":1975,\"sex\":\"male\",\"livingSituation\":\"alone\"}")
                .andExpect(status().isOk());

        putAbout(
                        asAdmin(owner, TestOwner.EMAIL),
                        "{\"birthYear\":1975,\"sex\":null,\"livingSituation\":\"alone\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sex").isEmpty());

        assertThat(aboutYou.forUser(owner)).isEqualTo(new AboutYou(1975, null, "alone"));
    }

    // Owner only: each person reads and writes only their own, a guest included, and nothing the
    // household reads carries anyone's About you.
    @Test
    void aboutYouIsOwnerOnly() throws Exception {
        putAbout(
                        asAdmin(owner, TestOwner.EMAIL),
                        "{\"birthYear\":1960,\"sex\":\"male\",\"livingSituation\":\"partner\"}")
                .andExpect(status().isOk());
        memberships.setRole(household, pat, Role.GUEST);

        mvc.perform(get("/api/v1/me/about").with(asGuest(pat, PAT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.birthYear").isEmpty());
        putAbout(asGuest(pat, PAT), "{\"birthYear\":1999,\"livingSituation\":\"parents\"}")
                .andExpect(status().isOk());

        assertThat(aboutYou.forUser(owner)).isEqualTo(new AboutYou(1960, "male", "partner"));
        assertThat(aboutYou.forUser(pat)).isEqualTo(new AboutYou(1999, null, "parents"));
        for (String path : new String[] {"/api/v1/me", "/api/v1/household"}) {
            mvc.perform(get(path).with(asAdmin(owner, TestOwner.EMAIL)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$..birthYear").isEmpty())
                    .andExpect(jsonPath("$..sex").isEmpty())
                    .andExpect(jsonPath("$..livingSituation").isEmpty());
        }
        // No path reads someone else's.
        mvc.perform(get("/api/v1/people/" + pat + "/about").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isNotFound());
    }
}
