package com.rankedfinance.accounts;

import static com.rankedfinance.TestOwner.asAdmin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.HouseholdRepository;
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

// No RENTCAST_API_KEY in tests, so there is no valuer bean.
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AssetControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired HouseholdRepository households;

    UUID ownerId;
    UUID household;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, ownerId);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void optionsSayAddressLookupIsOffWithoutAKey() throws Exception {
        mvc.perform(get("/api/v1/accounts/assets/options").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addressLookup").value(false));
    }

    @Test
    void estimateWithoutAKeyIsProviderNotConfigured() throws Exception {
        mvc.perform(
                        post("/api/v1/accounts/assets/estimate")
                                .with(asAdmin(ownerId, TestOwner.EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"address\":\"1 Main St, Austin, TX 78701\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("provider_not_configured"));
    }

    @Test
    void aHomeWithAnAddressAndNoValueNeedsALookup() throws Exception {
        mvc.perform(
                        post("/api/v1/accounts/assets")
                                .with(asAdmin(ownerId, TestOwner.EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"kind\":\"property\",\"name\":\"Home\","
                                                + "\"address\":\"1 Main St, Austin, TX 78701\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("provider_not_configured"));
    }

    @Test
    void addingAHomeClearsIOwnNoHome() throws Exception {
        households.setOwnsNoHome(household, true);
        mvc.perform(
                        post("/api/v1/accounts/assets")
                                .with(asAdmin(ownerId, TestOwner.EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"kind\":\"property\",\"name\":\"Home\","
                                                + "\"value\":\"300000\"}"))
                .andExpect(status().isCreated());
        org.junit.jupiter.api.Assertions.assertFalse(households.ownsNoHome(household));
    }

    @Test
    void addingACarKeepsIOwnNoHome() throws Exception {
        households.setOwnsNoHome(household, true);
        mvc.perform(
                        post("/api/v1/accounts/assets")
                                .with(asAdmin(ownerId, TestOwner.EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"kind\":\"other_asset\",\"name\":\"Car\","
                                                + "\"value\":\"9000\"}"))
                .andExpect(status().isCreated());
        org.junit.jupiter.api.Assertions.assertTrue(households.ownsNoHome(household));
    }

    @Test
    void signedOutIsRefused() throws Exception {
        mvc.perform(get("/api/v1/accounts/assets/options")).andExpect(status().isUnauthorized());
    }
}
