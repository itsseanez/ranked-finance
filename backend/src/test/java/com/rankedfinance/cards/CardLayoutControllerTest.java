package com.rankedfinance.cards;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asGuest;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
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

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CardLayoutControllerTest {

    private static final String BASE = "/api/v1/card-layouts";
    private static final String MERCHANTS_HIDDEN =
            """
            {"cards":[{"key":"pace","hidden":false},{"key":"merchants","hidden":true}]}""";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired MembershipRepository memberships;

    UUID ownerId;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(jdbc);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private RequestPostProcessor owner() {
        return asAdmin(ownerId, TestOwner.EMAIL);
    }

    private ResultActions save(RequestPostProcessor who, String path, String body)
            throws Exception {
        return mvc.perform(
                put(BASE + path)
                        .with(who)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    // The page in the path has a dot in it (reports.spending).
    @Test
    void aDottedPageSavesReadsAndResets() throws Exception {
        save(owner(), "/reports.spending/web", MERCHANTS_HIDDEN).andExpect(status().isNoContent());

        mvc.perform(get(BASE).with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.layouts.length()").value(1))
                .andExpect(jsonPath("$.layouts[0].page").value("reports.spending"))
                .andExpect(jsonPath("$.layouts[0].device").value("web"))
                .andExpect(jsonPath("$.layouts[0].cards[0].key").value("pace"))
                .andExpect(jsonPath("$.layouts[0].cards[1].hidden").value(true));

        for (int i = 0; i < 2; i++) {
            mvc.perform(delete(BASE + "/reports.spending/web").with(owner()).with(csrf()))
                    .andExpect(status().isNoContent());
        }
        mvc.perform(get(BASE).with(owner())).andExpect(jsonPath("$.layouts.length()").value(0));
    }

    @Test
    void anotherPersonsLayoutIsNeverReturned() throws Exception {
        save(owner(), "/reports.spending/web", MERCHANTS_HIDDEN).andExpect(status().isNoContent());
        UUID stranger = TestOwner.createPerson(jdbc, "other@example.com", "Stranger");

        mvc.perform(get(BASE).with(asAdmin(stranger, "other@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.layouts.length()").value(0));
    }

    @Test
    void badPagesDevicesAndCardsAre400ProblemDetails() throws Exception {
        for (String path : new String[] {"/reports.income/web", "/reports.spending/tablet"}) {
            assertRefused(save(owner(), path, MERCHANTS_HIDDEN));
            assertRefused(mvc.perform(delete(BASE + path).with(owner()).with(csrf())));
        }
        assertRefused(save(owner(), "/home/web", MERCHANTS_HIDDEN));
        assertRefused(save(owner(), "/home/web", "{}"));
        assertRefused(save(owner(), "/home/web", "{\"cards\":[null]}"));
        assertRefused(
                save(
                        owner(),
                        "/home/web",
                        "{\"cards\":[{\"key\":\"compare\",\"hidden\":false},"
                                + "{\"key\":\"compare\",\"hidden\":false}]}"));
    }

    private static void assertRefused(ResultActions result) throws Exception {
        result.andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.error").value("validation_failed"));
    }

    @Test
    void signedOutIs401() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mvc.perform(delete(BASE + "/home/web").with(csrf())).andExpect(status().isUnauthorized());
    }

    @Test
    void aGuestReadsButNeverWrites() throws Exception {
        UUID household = TestOwner.householdOf(jdbc, ownerId);
        UUID guestId = TestOwner.addMember(jdbc, household, "guest@example.com", "Guest");
        memberships.setRole(household, guestId, Role.GUEST);
        RequestPostProcessor guest = asGuest(guestId, "guest@example.com");

        mvc.perform(get(BASE).with(guest)).andExpect(status().isOk());
        save(guest, "/reports.spending/web", MERCHANTS_HIDDEN).andExpect(status().isForbidden());
        mvc.perform(delete(BASE + "/reports.spending/web").with(guest).with(csrf()))
                .andExpect(status().isForbidden());
    }
}
