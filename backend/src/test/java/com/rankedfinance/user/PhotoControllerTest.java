package com.rankedfinance.user;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asGuest;
import static com.rankedfinance.TestOwner.asMember;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Profile photos (households UX polish, Task 1b; ADR 0031): your own photo goes up as the raw
 * request body, is recognised by its bytes, and is shown only to you and the people you share a
 * household with.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PhotoControllerTest {

    static final String SAM_EMAIL = "sam@example.com";
    static final int MAX_BYTES = 512 * 1024;

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbcClient;
    @Autowired UserRepository users;
    @Autowired MembershipRepository memberships;

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbcClient);
    }

    // --- Image bytes: only the first bytes matter to the server ---

    static byte[] png(int size) {
        return withHeader(size, new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
    }

    static byte[] jpeg(int size) {
        return withHeader(size, new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0});
    }

    static byte[] webp(int size) {
        return withHeader(
                size, new byte[] {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P'});
    }

    private static byte[] withHeader(int size, byte[] header) {
        byte[] bytes = new byte[size];
        Arrays.fill(bytes, (byte) 7);
        System.arraycopy(header, 0, bytes, 0, header.length);
        return bytes;
    }

    private static RequestPostProcessor both(
            RequestPostProcessor first, RequestPostProcessor then) {
        return request -> then.postProcessRequest(first.postProcessRequest(request));
    }

    private ResultActions upload(RequestPostProcessor who, String contentType, byte[] body)
            throws Exception {
        return mvc.perform(
                put("/api/v1/me/photo")
                        .with(who)
                        .with(csrf())
                        .contentType(contentType)
                        .content(body));
    }

    private ResultActions fetch(RequestPostProcessor who, UUID person) throws Exception {
        return mvc.perform(get("/api/v1/people/" + person + "/photo").with(who));
    }

    // --- Tests ---

    @Test
    void uploadThenFetchYourPhoto() throws Exception {
        UUID id = TestOwner.create(jdbcClient);
        RequestPostProcessor me = asAdmin(id, TestOwner.EMAIL);
        byte[] photo = png(2_000);

        upload(me, "image/png", photo).andExpect(status().isNoContent());

        String etag =
                fetch(me, id)
                        .andExpect(status().isOk())
                        .andExpect(content().contentType("image/png"))
                        .andExpect(content().bytes(photo))
                        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                        .andExpect(header().string("Content-Security-Policy", "default-src 'none'"))
                        .andExpect(header().string("Cache-Control", "private, max-age=300"))
                        .andExpect(header().string("Cross-Origin-Resource-Policy", "same-origin"))
                        .andExpect(header().exists("ETag"))
                        .andReturn()
                        .getResponse()
                        .getHeader("ETag");
        // The browser revalidates with the ETag and gets 304 while the photo hasn't changed.
        mvc.perform(get("/api/v1/people/" + id + "/photo").with(me).header("If-None-Match", etag))
                .andExpect(status().isNotModified());
        // /me's photoVersion is the ETag's value, so the frontend's ?v= changes with the photo.
        String version = photoVersion(me);
        assertThat("\"" + version + "\"").isEqualTo(etag);
        // The server ignores the query the frontend adds.
        mvc.perform(get("/api/v1/people/" + id + "/photo").param("v", version).with(me))
                .andExpect(status().isOk())
                .andExpect(content().bytes(photo));

        // JPEG and WebP too; the stored type is the one the bytes say, whatever the header said.
        upload(me, "image/png", jpeg(1_000)).andExpect(status().isNoContent());
        fetch(me, id).andExpect(content().contentType("image/jpeg"));
        upload(me, "application/octet-stream", webp(1_000)).andExpect(status().isNoContent());
        String newEtag =
                fetch(me, id)
                        .andExpect(content().contentType("image/webp"))
                        .andExpect(header().string("ETag", org.hamcrest.Matchers.not(etag)))
                        .andReturn()
                        .getResponse()
                        .getHeader("ETag");
        assertThat(photoVersion(me)).isNotEqualTo(version);
        assertThat("\"" + photoVersion(me) + "\"").isEqualTo(newEtag);
    }

    private String photoVersion(RequestPostProcessor who) throws Exception {
        String body =
                mvc.perform(get("/api/v1/me").with(who))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(body, "$.photoVersion");
    }

    @Test
    void rejectsNonImagesByContentNotName() throws Exception {
        UUID id = TestOwner.create(jdbcClient);
        RequestPostProcessor me = asAdmin(id, TestOwner.EMAIL);
        byte[] text = "hello, this is not a picture".getBytes(StandardCharsets.UTF_8);
        byte[] svg =
                "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
                        .getBytes(StandardCharsets.UTF_8);
        // Starts like a WebP (RIFF) but is a WAV file.
        byte[] wav = "RIFF\0\0\0\0WAVEfmt ".getBytes(StandardCharsets.US_ASCII);

        for (byte[] body : new byte[][] {text, svg, wav, new byte[0]}) {
            for (String type : new String[] {"image/png", "image/svg+xml"}) {
                upload(me, type, body)
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.error").value("validation_failed"))
                        .andExpect(jsonPath("$.errors[0].field").value("photo"));
            }
        }
        fetch(me, id).andExpect(status().isNotFound());
    }

    @Test
    void rejectsOversizePhotos() throws Exception {
        UUID id = TestOwner.create(jdbcClient);
        RequestPostProcessor me = asAdmin(id, TestOwner.EMAIL);

        upload(me, "image/png", png(MAX_BYTES + 1))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("photo"));
        // Far past the limit: still a problem detail, not a container error page.
        upload(me, "image/png", png(3 * 1024 * 1024))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("photo"));
        fetch(me, id).andExpect(status().isNotFound());

        upload(me, "image/png", png(MAX_BYTES)).andExpect(status().isNoContent());
        fetch(me, id).andExpect(status().isOk());
    }

    // Seen by anyone the person shares a household with, whichever household either works in.
    @Test
    void householdMatesSeeYourPhoto() throws Exception {
        UUID owner = TestOwner.create(jdbcClient);
        UUID household = TestOwner.householdOf(jdbcClient, owner);
        UUID sam = TestOwner.createPerson(jdbcClient, SAM_EMAIL, "Sam");
        memberships.add(household, sam, Role.GUEST);
        byte[] photo = png(500);
        upload(asAdmin(owner, TestOwner.EMAIL), "image/png", photo)
                .andExpect(status().isNoContent());

        // Sam works in his own household; the owner's is one of his others.
        fetch(asAdmin(sam, SAM_EMAIL), owner)
                .andExpect(status().isOk())
                .andExpect(content().bytes(photo));
        fetch(both(asGuest(sam, SAM_EMAIL), TestOwner.inHousehold(household)), owner)
                .andExpect(status().isOk());

        // Once he's no longer in it, the owner is a stranger again.
        memberships.remove(household, sam);
        fetch(asAdmin(sam, SAM_EMAIL), owner).andExpect(status().isNotFound());
    }

    // No existence leak: a stranger's photo, a missing person, and a mate without one look alike.
    @Test
    void strangersGet404() throws Exception {
        UUID owner = TestOwner.create(jdbcClient);
        UUID household = TestOwner.householdOf(jdbcClient, owner);
        UUID sam = TestOwner.createPerson(jdbcClient, SAM_EMAIL, "Sam");
        UUID pat = TestOwner.createPerson(jdbcClient, "pat@example.com", "Pat");
        memberships.add(household, pat, Role.MEMBER);
        upload(asAdmin(owner, TestOwner.EMAIL), "image/png", png(500))
                .andExpect(status().isNoContent());

        fetch(asAdmin(sam, SAM_EMAIL), owner)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
        fetch(asAdmin(sam, SAM_EMAIL), UUID.randomUUID()).andExpect(status().isNotFound());
        // Pat shares the household but has no photo.
        fetch(asAdmin(owner, TestOwner.EMAIL), pat).andExpect(status().isNotFound());
    }

    @Test
    void deleteRemovesIt() throws Exception {
        UUID id = TestOwner.create(jdbcClient);
        RequestPostProcessor me = asAdmin(id, TestOwner.EMAIL);
        upload(me, "image/png", png(500)).andExpect(status().isNoContent());

        mvc.perform(delete("/api/v1/me/photo").with(me).with(csrf()))
                .andExpect(status().isNoContent());

        fetch(me, id).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/me").with(me))
                .andExpect(jsonPath("$.hasPhoto").value(false))
                .andExpect(jsonPath("$.photoVersion").value(org.hamcrest.Matchers.nullValue()));
        // Removing a photo that isn't there is fine too.
        mvc.perform(delete("/api/v1/me/photo").with(me).with(csrf()))
                .andExpect(status().isNoContent());
    }

    // Like renaming yourself: guests and people with no household have a profile too.
    @Test
    void guestMayAddAPhoto() throws Exception {
        UUID owner = TestOwner.create(jdbcClient);
        UUID household = TestOwner.householdOf(jdbcClient, owner);
        UUID sam = TestOwner.createPerson(jdbcClient, SAM_EMAIL, "Sam");
        memberships.add(household, sam, Role.GUEST);
        users.setCurrentHousehold(sam, household);
        RequestPostProcessor guest =
                both(asGuest(sam, SAM_EMAIL), TestOwner.inHousehold(household));

        upload(guest, "image/jpeg", jpeg(800)).andExpect(status().isNoContent());
        fetch(guest, sam).andExpect(status().isOk());
        mvc.perform(delete("/api/v1/me/photo").with(guest).with(csrf()))
                .andExpect(status().isNoContent());

        UUID loner = TestOwner.createPerson(jdbcClient, "pat@example.com", "Pat");
        memberships.remove(TestOwner.householdOf(jdbcClient, loner), loner);
        users.setCurrentHousehold(loner, null);
        RequestPostProcessor alone = asAdmin(loner, "pat@example.com");
        upload(alone, "image/png", png(800)).andExpect(status().isNoContent());
        fetch(alone, loner).andExpect(status().isOk());
        mvc.perform(get("/api/v1/me").with(alone)).andExpect(jsonPath("$.hasPhoto").value(true));
        mvc.perform(delete("/api/v1/me/photo").with(alone).with(csrf()))
                .andExpect(status().isNoContent());
    }

    @Test
    void meReportsHasPhoto() throws Exception {
        UUID id = TestOwner.create(jdbcClient);
        RequestPostProcessor me = asAdmin(id, TestOwner.EMAIL);
        mvc.perform(get("/api/v1/me").with(me))
                .andExpect(jsonPath("$.hasPhoto").value(false))
                .andExpect(jsonPath("$.photoVersion").value(org.hamcrest.Matchers.nullValue()));

        upload(me, "image/png", png(500)).andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/me").with(me))
                .andExpect(jsonPath("$.hasPhoto").value(true))
                .andExpect(
                        jsonPath("$.photoVersion")
                                .value(org.hamcrest.Matchers.matchesRegex("\\d+")));
        assertThat(
                        jdbcClient
                                .sql("select content_type from user_photos where user_id = :id")
                                .param("id", id)
                                .query(String.class)
                                .single())
                .isEqualTo("image/png");
    }

    // A member's upload is allowed too (the general write rule), not only the guest exception.
    @Test
    void memberMayAddAPhoto() throws Exception {
        UUID owner = TestOwner.create(jdbcClient);
        UUID household = TestOwner.householdOf(jdbcClient, owner);
        UUID sam = TestOwner.createPerson(jdbcClient, SAM_EMAIL, "Sam");
        memberships.add(household, sam, Role.MEMBER);
        users.setCurrentHousehold(sam, household);

        upload(asMember(sam, SAM_EMAIL), "image/webp", webp(800)).andExpect(status().isNoContent());
        fetch(asAdmin(owner, TestOwner.EMAIL), sam)
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/webp"));
    }
}
