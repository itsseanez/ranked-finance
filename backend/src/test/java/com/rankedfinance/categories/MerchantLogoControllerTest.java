package com.rankedfinance.categories;

import static com.rankedfinance.TestOwner.asAdmin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.UserRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MerchantLogoControllerTest {

    @Autowired MockMvc mvc;
    @Autowired MerchantLogoRepository logos;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;

    UUID ownerId;
    RequestPostProcessor owner;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, ownerId));
        owner = asAdmin(ownerId, TestOwner.EMAIL);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID logo(String key, byte[] image) {
        logos.save(TestOwner.householdOf(jdbc, ownerId), key, image, "#112233", Instant.now());
        return jdbc.sql(
                        "select id from merchant_logos where household_id = :u and merchant_key = :k")
                .param("u", TestOwner.householdOf(jdbc, ownerId))
                .param("k", key)
                .query(UUID.class)
                .single();
    }

    @Test
    void logoIsServedAsAPng() throws Exception {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 1, 2};
        UUID id = logo("shop", png);

        mvc.perform(get("/api/v1/merchant-logos/" + id).with(owner))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("Cache-Control", "max-age=86400, private"))
                .andExpect(content().bytes(png));
    }

    @Test
    void missingLogoIsNotFound() throws Exception {
        mvc.perform(get("/api/v1/merchant-logos/" + UUID.randomUUID()).with(owner))
                .andExpect(status().isNotFound());
        UUID failed = logo("failed shop", null);
        mvc.perform(get("/api/v1/merchant-logos/" + failed).with(owner))
                .andExpect(status().isNotFound());
    }

    // Someone in another household asks for this household's logo.
    @Test
    void anotherHouseholdsLogoIsNotFound() throws Exception {
        UUID id = logo("shop", new byte[] {1, 2});

        mvc.perform(
                        get("/api/v1/merchant-logos/" + id)
                                .with(
                                        asAdmin(
                                                TestOwner.createPerson(
                                                        jdbc, "stranger@example.com", "Stranger"),
                                                "stranger@example.com")))
                .andExpect(status().isNotFound());
    }

    @Test
    void signedOutIs401() throws Exception {
        mvc.perform(get("/api/v1/merchant-logos/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }
}
