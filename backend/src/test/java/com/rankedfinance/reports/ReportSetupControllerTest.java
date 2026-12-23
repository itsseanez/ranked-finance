package com.rankedfinance.reports;

import static com.rankedfinance.TestOwner.asAdmin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.UserRepository;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class})
class ReportSetupControllerTest {

    static final String SECTIONS =
            """
            [{"key":"cash_flow","hidden":false,"view":"chart"},
             {"key":"spending","hidden":false,"view":"bars"},
             {"key":"income_spending","hidden":false,"view":"chart"},
             {"key":"net_worth","hidden":false,"view":"chart"}]""";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;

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

    private String save(String name) throws Exception {
        String body = "{\"name\":\"" + name + "\",\"setup\":{\"sections\":" + SECTIONS + "}}";
        return mvc.perform(
                        post("/api/v1/reports/saved")
                                .with(owner())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value(name))
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    @Test
    void layoutRoundTripsWith204OnPut() throws Exception {
        mvc.perform(get("/api/v1/reports/layout").with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.setup.sections[0].key").value("cash_flow"))
                .andExpect(jsonPath("$.droppedFilters").value(0));
        mvc.perform(
                        put("/api/v1/reports/layout")
                                .with(owner())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"setup\":{\"sections\":" + SECTIONS + "}}"))
                .andExpect(status().isNoContent());
    }

    @Test
    void unauthenticatedIs401() throws Exception {
        mvc.perform(get("/api/v1/reports/layout")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/reports/saved")).andExpect(status().isUnauthorized());
    }

    @Test
    void controllerReturnsProblemDetailsFor404And409() throws Exception {
        mvc.perform(get("/api/v1/reports/saved/" + UUID.randomUUID()).with(owner()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));

        save("Monthly");
        mvc.perform(
                        post("/api/v1/reports/saved")
                                .with(owner())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"name\":\"monthly\",\"setup\":{\"sections\":"
                                                + SECTIONS
                                                + "}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("conflict"))
                .andExpect(
                        jsonPath("$.detail")
                                .value("This household already has a report called 'monthly'"));
    }

    @Test
    void controllerScopesToTheSignedInUser() throws Exception {
        String created = save("Mine");
        String id = created.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        // Another signed-in id: every query is scoped by user id, so it sees nothing of the
        // owner's.
        RequestPostProcessor stranger =
                asAdmin(
                        TestOwner.createPerson(jdbc, "other@example.com", "Stranger"),
                        "other@example.com");

        mvc.perform(get("/api/v1/reports/saved").with(stranger))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/reports/saved/" + id).with(stranger))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/reports/saved/" + id).with(stranger).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/reports/saved/" + id).with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.droppedFilters").value(0));
        mvc.perform(delete("/api/v1/reports/saved/" + id).with(owner()).with(csrf()))
                .andExpect(status().isNoContent());
    }

    @Test
    void putRenamesAndReturnsTheSummary() throws Exception {
        String created = save("Monthly");
        String id = created.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        mvc.perform(
                        put("/api/v1/reports/saved/" + id)
                                .with(owner())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Yearly\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.name").value("Yearly"));
        mvc.perform(get("/api/v1/reports/saved/" + id).with(owner()))
                .andExpect(jsonPath("$.name").value("Yearly"))
                .andExpect(jsonPath("$.setup.sections.length()").value(4));
    }

    @Test
    void validationFailuresAreProblemDetails() throws Exception {
        mvc.perform(
                        post("/api/v1/reports/saved")
                                .with(owner())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"name\":\""
                                                + "x".repeat(61)
                                                + "\",\"setup\":{\"sections\":"
                                                + SECTIONS
                                                + "}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        mvc.perform(
                        put("/api/v1/reports/layout")
                                .with(owner())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"setup\":{\"sections\":[{\"key\":\"bogus\","
                                                + "\"hidden\":false,\"view\":\"chart\"}]}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));
    }
}
