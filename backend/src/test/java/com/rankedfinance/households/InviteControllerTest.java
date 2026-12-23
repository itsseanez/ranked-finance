package com.rankedfinance.households;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asGuest;
import static com.rankedfinance.TestOwner.asMember;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.webauthn.api.AuthenticatorTransport;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.ImmutableCredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCose;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialParameters;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialType;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;

// Invites (spec, Invites): an admin creates a single-use link; a new person registers a passkey
// through an invite session, and an existing person joins after signing in. A real passkey can't
// run in MockMvc, so the relying party is mocked to accept the registration; everything around it
// (the security chain, the invite session, the join) is real.
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InviteControllerTest {

    private static final String INVALID = "This invite link isn't valid. Ask for a new one.";

    // Shaped like a browser's credential.toJSON() from navigator.credentials.create(); the mock
    // ignores its contents.
    private static final String REGISTRATION =
            """
            {"publicKey":{"label":"My passkey","credential":{
              "id":"AQID","rawId":"AQID","type":"public-key","clientExtensionResults":{},
              "authenticatorAttachment":"platform",
              "response":{"attestationObject":"AQID","clientDataJSON":"AQID",
                          "transports":["internal"]}}}}
            """;

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired MembershipRepository memberships;
    @Autowired JsonMapper json;
    @MockitoBean WebAuthnRelyingPartyOperations passkeyOperations;

    UUID admin;
    UUID household;
    // Each test is its own client, so the limiter's failures from one test don't reach the next.
    String clientIp;

    @BeforeEach
    void setUp() {
        admin = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, admin);
        clientIp = "10.%d.%d.%d".formatted(rnd(), rnd(), rnd());
        when(passkeyOperations.createPublicKeyCredentialCreationOptions(any()))
                .thenReturn(
                        PublicKeyCredentialCreationOptions.builder()
                                .rp(
                                        PublicKeyCredentialRpEntity.builder()
                                                .id("localhost")
                                                .name("Ranked Finance")
                                                .build())
                                .user(
                                        ImmutablePublicKeyCredentialUserEntity.builder()
                                                .name("new@example.com")
                                                .id(Bytes.random())
                                                .displayName("new@example.com")
                                                .build())
                                .challenge(Bytes.random())
                                .pubKeyCredParams(PublicKeyCredentialParameters.ES256)
                                .build());
        when(passkeyOperations.registerCredential(any()))
                .thenReturn(
                        ImmutableCredentialRecord.builder()
                                .credentialType(PublicKeyCredentialType.PUBLIC_KEY)
                                .credentialId(Bytes.random())
                                .userEntityUserId(Bytes.random())
                                .publicKey(new ImmutablePublicKeyCose(new byte[] {1, 2, 3}))
                                .signatureCount(0)
                                .uvInitialized(true)
                                .transports(Set.of(AuthenticatorTransport.INTERNAL))
                                .backupEligible(false)
                                .backupState(false)
                                .created(Instant.now())
                                .lastUsed(Instant.now())
                                .label("My passkey")
                                .build());
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void onlyAdminsCreateInvites() throws Exception {
        UUID member = TestOwner.addMember(jdbc, household, "mo@example.com", "Mo");
        UUID guest = TestOwner.addMember(jdbc, household, "gil@example.com", "Gil");
        memberships.setRole(household, guest, Role.GUEST);

        for (RequestPostProcessor notAdmin :
                List.of(asMember(member, "mo@example.com"), asGuest(guest, "gil@example.com"))) {
            mvc.perform(
                            post("/api/v1/household/invites")
                                    .with(notAdmin)
                                    .with(csrf())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"role\":\"member\"}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("forbidden"));
            mvc.perform(get("/api/v1/household/invites").with(notAdmin))
                    .andExpect(status().isForbidden());
            mvc.perform(
                            delete("/api/v1/household/invites/" + UUID.randomUUID())
                                    .with(notAdmin)
                                    .with(csrf()))
                    .andExpect(status().isForbidden());
        }
        assertThat(invitationCount()).isZero();

        MvcResult created =
                mvc.perform(
                                post("/api/v1/household/invites")
                                        .with(asAdmin(admin, TestOwner.EMAIL))
                                        .with(csrf())
                                        .header("Origin", "http://localhost:5173")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"role\":\"guest\",\"name\":\"Sam\"}"))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.id").isNotEmpty())
                        .andReturn();
        String url =
                json.readTree(created.getResponse().getContentAsString()).get("url").asString();
        assertThat(url).matches("http://localhost:5173/invite#[A-Za-z0-9_-]{43}");
        assertThat(invitationCount()).isEqualTo(1);
    }

    @Test
    void adminListsAndRevokesPendingInvitesWithoutTokens() throws Exception {
        String token = createInvite(Role.MEMBER, "Sam");

        MvcResult list =
                mvc.perform(get("/api/v1/household/invites").with(asAdmin(admin, TestOwner.EMAIL)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.length()").value(1))
                        .andExpect(jsonPath("$[0].role").value("member"))
                        .andExpect(jsonPath("$[0].name").value("Sam"))
                        .andExpect(jsonPath("$[0].expiresAt").isNotEmpty())
                        .andReturn();
        String body = list.getResponse().getContentAsString();
        assertThat(body).doesNotContain(token).doesNotContain("token").doesNotContain("url");
        String id = json.readTree(body).get(0).get("id").asString();

        mvc.perform(
                        delete("/api/v1/household/invites/" + id)
                                .with(asAdmin(admin, TestOwner.EMAIL))
                                .with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(
                        delete("/api/v1/household/invites/" + id)
                                .with(asAdmin(admin, TestOwner.EMAIL))
                                .with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/household/invites").with(asAdmin(admin, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.length()").value(0));
        accept(new MockHttpSession(), token, "new@example.com")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invite_invalid"));
    }

    @Test
    void inviteSessionCanOnlyRegisterAPasskey() throws Exception {
        String token = createInvite(Role.MEMBER, null);
        MockHttpSession session = new MockHttpSession();
        String before = session.getId();

        MvcResult accepted =
                accept(session, token, "new@example.com")
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.signInFirst").value(false))
                        .andExpect(jsonPath("$.joined").value(false))
                        .andReturn();

        // A new session ID and CSRF token.
        MockHttpSession invite = (MockHttpSession) accepted.getRequest().getSession(false);
        assertThat(invite.getId()).isNotEqualTo(before);
        assertThat(clearsCsrfToken(accepted.getResponse())).isTrue();
        // Passkey registration works...
        mvc.perform(post("/webauthn/register/options").session(invite).with(csrf()))
                .andExpect(status().isOk());
        // ...and nothing else does.
        mvc.perform(get("/api/v1/me").session(invite)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/household/invites").session(invite))
                .andExpect(status().isForbidden());
        mvc.perform(
                        post("/api/v1/households")
                                .session(invite)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"name\":\"Mine\",\"homeCurrency\":\"USD\","
                                                + "\"timeZone\":\"America/Toronto\"}"))
                .andExpect(status().isForbidden());
        // Nobody was created yet, and the invite is still open.
        assertThat(users.findByEmail("new@example.com")).isEmpty();
        assertThat(usedAt()).isNull();
        // Signing out works.
        mvc.perform(post("/logout").session(invite).with(csrf())).andExpect(status().isNoContent());
    }

    @Test
    void newPersonJoinsWithTheInvitedRole() throws Exception {
        String token = createInvite(Role.GUEST, null);
        MockHttpSession session = new MockHttpSession();
        MockHttpSession invite =
                (MockHttpSession)
                        accept(session, token, "new@example.com")
                                .andExpect(status().isOk())
                                .andReturn()
                                .getRequest()
                                .getSession(false);
        mvc.perform(post("/webauthn/register/options").session(invite).with(csrf()))
                .andExpect(status().isOk());
        String before = invite.getId();

        MvcResult registered = register(invite).andExpect(status().isOk()).andReturn();

        UUID person = users.findByEmail("new@example.com").orElseThrow().id();
        assertThat(memberships.role(household, person)).contains(Role.GUEST);
        assertThat(users.currentHouseholdId(person)).contains(household);
        assertThat(users.findById(person).orElseThrow().displayName()).isEqualTo("New Person");
        assertThat(usedAt()).isNotNull();
        MockHttpSession after = (MockHttpSession) registered.getRequest().getSession(false);
        assertThat(after.getId()).isNotEqualTo(before);
        assertThat(clearsCsrfToken(registered.getResponse())).isTrue();
        // The invite session is spent: it can't register a second passkey. (Spring answers the
        // options step for any authenticated session itself, before the URL rules; saving one is
        // what the rules guard.)
        register(after).andExpect(status().isForbidden());
    }

    // Two people opened the same link: the first to finish registering joins. The second's
    // invite session is then spent: it can't start or finish a registration. (A true race, both
    // registering at once, is refused inside the join's transaction; InviteServiceTest.)
    @Test
    void spentInviteSessionCannotRegister() throws Exception {
        String token = createInvite(Role.MEMBER, null);
        MockHttpSession first = inviteSession(token, "first@example.com");
        MockHttpSession second = inviteSession(token, "second@example.com");

        register(first).andExpect(status().isOk());

        mvc.perform(post("/webauthn/register/options").session(second).with(csrf()))
                .andExpect(status().isForbidden());
        register(second).andExpect(status().isForbidden());
        assertThat(users.findByEmail("first@example.com")).isPresent();
        assertThat(users.findByEmail("second@example.com")).isEmpty();
    }

    // Revoked or expired after the session started: the session can't start a ceremony.
    @Test
    void inviteSessionEndsWithItsInvite() throws Exception {
        String revoked = createInvite(Role.MEMBER, null);
        MockHttpSession revokedSession = inviteSession(revoked, "rev@example.com");
        String expired = createInvite(Role.MEMBER, null);
        MockHttpSession expiredSession = inviteSession(expired, "exp@example.com");
        TestHousehold.run(
                household,
                () -> {
                    jdbc.sql(
                                    "update invitations set revoked_at = now() where id = (select id"
                                            + " from invitations order by created_at, id limit 1)")
                            .update();
                    jdbc.sql(
                                    "update invitations set expires_at = now() - interval '1 second'"
                                            + " where revoked_at is null")
                            .update();
                });

        for (MockHttpSession spent : List.of(revokedSession, expiredSession)) {
            mvc.perform(post("/webauthn/register/options").session(spent).with(csrf()))
                    .andExpect(status().isForbidden());
            register(spent).andExpect(status().isForbidden());
        }
        assertThat(users.findByEmail("rev@example.com")).isEmpty();
        assertThat(users.findByEmail("exp@example.com")).isEmpty();
    }

    // One valid token mustn't let a client probe which emails have accounts without limit.
    @Test
    void signInFirstAnswersCountTowardTheLimit() throws Exception {
        String token = createInvite(Role.MEMBER, null);
        for (int i = 0; i < 10; i++) {
            TestOwner.createPerson(jdbc, "p" + i + "@example.com", "P" + i);
            accept(new MockHttpSession(), token, "p" + i + "@example.com")
                    .andExpect(jsonPath("$.signInFirst").value(true));
        }

        accept(new MockHttpSession(), token, "someone@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error").value("too_many_attempts"));
    }

    @Test
    void existingPersonJoinsAfterSigningIn() throws Exception {
        UUID pat = TestOwner.createPerson(jdbc, "pat@example.com", "Pat");
        String token = createInvite(Role.MEMBER, null);

        // Not signed in: asked to sign in first, with no session started.
        accept(new MockHttpSession(), token, "PAT@example.com")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signInFirst").value(true))
                .andExpect(jsonPath("$.joined").value(false));
        assertThat(memberships.role(household, pat)).isEmpty();
        assertThat(usedAt()).isNull();

        // Signed in as Pat (whose current household is their own).
        MockHttpSession session = new MockHttpSession();
        String before = session.getId();
        MvcResult joined =
                mvc.perform(
                                acceptRequest(token, "pat@example.com")
                                        .session(session)
                                        .with(asAdmin(pat, "pat@example.com")))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.signInFirst").value(false))
                        .andExpect(jsonPath("$.joined").value(true))
                        .andReturn();

        assertThat(memberships.role(household, pat)).contains(Role.MEMBER);
        assertThat(users.currentHouseholdId(pat)).contains(household);
        assertThat(usedAt()).isNotNull();
        MockHttpSession after = (MockHttpSession) joined.getRequest().getSession(false);
        assertThat(after.getId()).isNotEqualTo(before);
        assertThat(clearsCsrfToken(joined.getResponse())).isTrue();
        // The session switched to the household they joined.
        mvc.perform(get("/api/v1/me").session(after).with(asAdmin(pat, "pat@example.com")))
                .andExpect(jsonPath("$.household.id").value(household.toString()))
                .andExpect(jsonPath("$.role").value("member"));
    }

    // Review Focus 5: an invite link opened while signed in as someone else is refused, and the
    // invite stays unused.
    @Test
    void signedInAsSomeoneElseIsSignOutFirst() throws Exception {
        UUID ann = TestOwner.createPerson(jdbc, "ann@example.com", "Ann");
        TestOwner.createPerson(jdbc, "bob@example.com", "Bob");
        String token = createInvite(Role.MEMBER, null);

        for (String email : List.of("bob@example.com", "new@example.com")) {
            mvc.perform(acceptRequest(token, email).with(asAdmin(ann, "ann@example.com")))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("sign_out_first"));
        }

        assertThat(memberships.role(household, ann)).isEmpty();
        assertThat(usedAt()).isNull();
        assertThat(users.findByEmail("new@example.com")).isEmpty();
    }

    @Test
    void invalidReasonsShareOneMessage() throws Exception {
        String used = createInvite(Role.MEMBER, null);
        UUID pat = TestOwner.createPerson(jdbc, "pat@example.com", "Pat");
        mvc.perform(acceptRequest(used, "pat@example.com").with(asAdmin(pat, "pat@example.com")))
                .andExpect(status().isOk());
        String revoked = createInvite(Role.MEMBER, null);
        TestHousehold.run(
                household,
                () ->
                        jdbc.sql(
                                        "update invitations set revoked_at = now() where revoked_at is null"
                                                + " and used_at is null")
                                .update());
        String expired = createInvite(Role.MEMBER, null);
        TestHousehold.run(
                household,
                () ->
                        jdbc.sql(
                                        "update invitations set expires_at = now() - interval '1 second'"
                                                + " where revoked_at is null and used_at is null")
                                .update());

        List<String> bodies = new ArrayList<>();
        for (String token : List.of("no-such-token", used, revoked, expired)) {
            bodies.add(
                    accept(new MockHttpSession(), token, "new@example.com")
                            .andExpect(status().isBadRequest())
                            .andExpect(jsonPath("$.error").value("invite_invalid"))
                            .andExpect(jsonPath("$.detail").value(INVALID))
                            .andReturn()
                            .getResponse()
                            .getContentAsString());
        }
        // Not even the instance or anything else tells them apart.
        assertThat(bodies.stream().map(this::withoutInstance).distinct()).hasSize(1);
        assertThat(users.findByEmail("new@example.com")).isEmpty();
    }

    @Test
    void tooManyFailuresIs429() throws Exception {
        String token = createInvite(Role.MEMBER, null);
        for (int i = 0; i < 10; i++) {
            accept(new MockHttpSession(), "wrong-" + i, "new@example.com")
                    .andExpect(status().isBadRequest());
        }

        // Even the right token, once the client is over the limit.
        accept(new MockHttpSession(), token, "new@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error").value("too_many_attempts"));
        clientIp = "10.255.255.254";
        accept(new MockHttpSession(), token, "new@example.com").andExpect(status().isOk());
    }

    // The invite page says who invited you, to which household, and as what (plan Decisions).
    @Test
    void previewNamesHouseholdInviterAndRole() throws Exception {
        String token = createInvite(Role.GUEST, null);

        preview(token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.householdName").value("Owner's household"))
                .andExpect(jsonPath("$.invitedBy").value("Owner"))
                .andExpect(jsonPath("$.role").value("guest"));

        // An inviter who has since left the household isn't named.
        UUID ada = TestOwner.addMember(jdbc, household, "ada@example.com", "Ada");
        memberships.setRole(household, ada, Role.ADMIN);
        String fromAda = createInvite(ada, "ada@example.com", Role.MEMBER);
        memberships.remove(household, ada);

        preview(fromAda)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.householdName").value("Owner's household"))
                .andExpect(jsonPath("$.invitedBy").isEmpty())
                .andExpect(jsonPath("$.role").value("member"));
    }

    @Test
    void previewOfABadTokenIsInviteInvalidAndCounts() throws Exception {
        String token = createInvite(Role.MEMBER, null);
        String used = createInvite(Role.MEMBER, null);
        UUID pat = TestOwner.createPerson(jdbc, "pat@example.com", "Pat");
        mvc.perform(acceptRequest(used, "pat@example.com").with(asAdmin(pat, "pat@example.com")))
                .andExpect(status().isOk());

        List<String> bodies = new ArrayList<>();
        for (String bad : List.of("no-such-token", used, "x".repeat(500))) {
            bodies.add(
                    preview(bad)
                            .andExpect(status().isBadRequest())
                            .andExpect(jsonPath("$.error").value("invite_invalid"))
                            .andExpect(jsonPath("$.detail").value(INVALID))
                            .andReturn()
                            .getResponse()
                            .getContentAsString());
        }
        assertThat(bodies.stream().map(this::withoutInstance).distinct()).hasSize(1);
        for (int i = 3; i < 10; i++) {
            preview("wrong-" + i).andExpect(status().isBadRequest());
        }

        // Over the limit, even the right token is refused.
        preview(token)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error").value("too_many_attempts"));
    }

    @Test
    void previewDoesNotUseTheInvite() throws Exception {
        String token = createInvite(Role.MEMBER, null);

        preview(token).andExpect(status().isOk());
        preview(token).andExpect(status().isOk());

        assertThat(usedAt()).isNull();
        accept(new MockHttpSession(), token, "new@example.com").andExpect(status().isOk());
    }

    // Copy link on a pending invite issues a new token; the old link stops working (plan
    // Decisions).
    @Test
    void freshLinkReplacesTheOldOne() throws Exception {
        String old = createInvite(Role.MEMBER, "Sam");
        String id = onlyInviteId();

        String fresh =
                freshLink(id)
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String url = json.readTree(fresh).get("url").asString();
        assertThat(url).matches("http://localhost:5173/invite#[A-Za-z0-9_-]{43}");
        String token = url.substring(url.indexOf('#') + 1);
        assertThat(token).isNotEqualTo(old);

        preview(old)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invite_invalid"));
        preview(token).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("member"));
        // Still the same invite.
        assertThat(onlyInviteId()).isEqualTo(id);
        assertThat(invitationCount()).isEqualTo(1);
    }

    @Test
    void freshLinkRestartsTheExpiry() throws Exception {
        createInvite(Role.MEMBER, null);
        String id = onlyInviteId();
        TestHousehold.run(
                household,
                () ->
                        jdbc.sql("update invitations set expires_at = now() + interval '1 hour'")
                                .update());

        Instant before = Instant.now();
        freshLink(id).andExpect(status().isOk());
        Instant after = Instant.now();

        Instant expiresAt =
                TestHousehold.call(
                        household,
                        () ->
                                jdbc.sql("select expires_at from invitations")
                                        .query(Instant.class)
                                        .single());
        assertThat(expiresAt)
                .isBetween(
                        before.plus(java.time.Duration.ofDays(3)).minusSeconds(1),
                        after.plus(java.time.Duration.ofDays(3)).plusSeconds(1));
    }

    @Test
    void onlyAdminsMakeFreshLinks() throws Exception {
        String token = createInvite(Role.MEMBER, null);
        String id = onlyInviteId();
        UUID member = TestOwner.addMember(jdbc, household, "mo@example.com", "Mo");
        UUID guest = TestOwner.addMember(jdbc, household, "gil@example.com", "Gil");
        memberships.setRole(household, guest, Role.GUEST);

        for (RequestPostProcessor notAdmin :
                List.of(asMember(member, "mo@example.com"), asGuest(guest, "gil@example.com"))) {
            mvc.perform(
                            post("/api/v1/household/invites/" + id + "/link")
                                    .with(notAdmin)
                                    .with(csrf()))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("forbidden"));
        }
        preview(token).andExpect(status().isOk());
    }

    @Test
    void freshLinkForAUsedInviteIs404() throws Exception {
        String used = createInvite(Role.MEMBER, null);
        UUID pat = TestOwner.createPerson(jdbc, "pat@example.com", "Pat");
        mvc.perform(acceptRequest(used, "pat@example.com").with(asAdmin(pat, "pat@example.com")))
                .andExpect(status().isOk());
        String usedId = inviteIdWhere("used_at is not null");
        createInvite(Role.MEMBER, null);
        String revokedId = inviteIdWhere("used_at is null");
        mvc.perform(
                        delete("/api/v1/household/invites/" + revokedId)
                                .with(asAdmin(admin, TestOwner.EMAIL))
                                .with(csrf()))
                .andExpect(status().isNoContent());
        createInvite(Role.MEMBER, null);
        String expiredId = inviteIdWhere("used_at is null and revoked_at is null");
        TestHousehold.run(
                household,
                () ->
                        jdbc.sql(
                                        "update invitations set expires_at = now() - interval '1 second'"
                                                + " where id = :id")
                                .param("id", UUID.fromString(expiredId))
                                .update());

        for (String id : List.of(usedId, revokedId, expiredId, UUID.randomUUID().toString())) {
            freshLink(id)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error").value("not_found"));
        }
    }

    // An invite session started from the old link before Copy link refreshed it: the old link
    // stopped working, so finishing that registration is refused too. The new link still works.
    @Test
    void refreshedLinkEndsInviteSessionsFromTheOldLink() throws Exception {
        String old = createInvite(Role.MEMBER, null);
        MockHttpSession stale = inviteSession(old, "stale@example.com");

        String body =
                freshLink(onlyInviteId())
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String url = json.readTree(body).get("url").asString();
        String fresh = url.substring(url.indexOf('#') + 1);

        mvc.perform(post("/webauthn/register/options").session(stale).with(csrf()))
                .andExpect(status().isForbidden());
        register(stale).andExpect(status().isForbidden());
        assertThat(users.findByEmail("stale@example.com")).isEmpty();
        assertThat(usedAt()).isNull();

        register(inviteSession(fresh, "new@example.com")).andExpect(status().isOk());
        assertThat(users.findByEmail("new@example.com")).isPresent();
    }

    @Test
    void freshLinkForAnotherHouseholdsInviteIs404() throws Exception {
        UUID pat = TestOwner.createPerson(jdbc, "pat@example.com", "Pat");
        UUID patsHousehold = TestOwner.householdOf(jdbc, pat);
        mvc.perform(
                        post("/api/v1/household/invites")
                                .with(asAdmin(pat, "pat@example.com"))
                                .with(TestOwner.inHousehold(patsHousehold))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"role\":\"member\"}"))
                .andExpect(status().isCreated());
        String patsInvite =
                TestHousehold.call(
                        patsHousehold,
                        () ->
                                jdbc.sql("select id from invitations")
                                        .query(UUID.class)
                                        .single()
                                        .toString());

        freshLink(patsInvite)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
    }

    // The same limit as renaming yourself (PATCH /me): 60 characters, counted as code points, so
    // a name of emoji isn't cut short.
    @Test
    void acceptNameIsAtMostSixtyCharacters() throws Exception {
        String token = createInvite(Role.MEMBER, null);

        acceptNamed(token, "long@example.com", "x".repeat(61))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("displayName"));
        acceptNamed(token, "emoji@example.com", "\uD83D\uDE00".repeat(60))
                .andExpect(status().isOk());
        acceptNamed(token, "sixty@example.com", "x".repeat(60)).andExpect(status().isOk());
    }

    private ResultActions acceptNamed(String token, String email, String name) throws Exception {
        return mvc.perform(
                post("/api/v1/invites/accept")
                        .session(new MockHttpSession())
                        .with(csrf())
                        .with(
                                request -> {
                                    request.setRemoteAddr(clientIp);
                                    return request;
                                })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                json.writeValueAsString(
                                        java.util.Map.of(
                                                "token", token,
                                                "displayName", name,
                                                "email", email))));
    }

    private ResultActions preview(String token) throws Exception {
        return mvc.perform(
                post("/api/v1/invites/preview")
                        .with(csrf())
                        .with(
                                request -> {
                                    request.setRemoteAddr(clientIp);
                                    return request;
                                })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\"}"));
    }

    private ResultActions freshLink(String id) throws Exception {
        return mvc.perform(
                post("/api/v1/household/invites/" + id + "/link")
                        .with(asAdmin(admin, TestOwner.EMAIL))
                        .with(csrf())
                        .header("Origin", "http://localhost:5173"));
    }

    private String onlyInviteId() {
        return inviteIdWhere("true");
    }

    private String inviteIdWhere(String condition) {
        return TestHousehold.call(
                household,
                () ->
                        jdbc.sql("select id from invitations where " + condition)
                                .query(UUID.class)
                                .single()
                                .toString());
    }

    private String createInvite(UUID by, String email, Role role) throws Exception {
        MvcResult result =
                mvc.perform(
                                post("/api/v1/household/invites")
                                        .with(asAdmin(by, email))
                                        .with(TestOwner.inHousehold(household))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"role\":\"" + role.db() + "\"}"))
                        .andExpect(status().isCreated())
                        .andReturn();
        String url = json.readTree(result.getResponse().getContentAsString()).get("url").asString();
        return url.substring(url.indexOf('#') + 1);
    }

    private String createInvite(Role role, String name) throws Exception {
        String body =
                name == null
                        ? "{\"role\":\"" + role.db() + "\"}"
                        : "{\"role\":\"" + role.db() + "\",\"name\":\"" + name + "\"}";
        MvcResult result =
                mvc.perform(
                                post("/api/v1/household/invites")
                                        .with(asAdmin(admin, TestOwner.EMAIL))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                        .andExpect(status().isCreated())
                        .andReturn();
        String url = json.readTree(result.getResponse().getContentAsString()).get("url").asString();
        return url.substring(url.indexOf('#') + 1);
    }

    private MockHttpSession inviteSession(String token, String email) throws Exception {
        MockHttpSession invite =
                (MockHttpSession)
                        accept(new MockHttpSession(), token, email)
                                .andExpect(status().isOk())
                                .andReturn()
                                .getRequest()
                                .getSession(false);
        mvc.perform(post("/webauthn/register/options").session(invite).with(csrf()))
                .andExpect(status().isOk());
        return invite;
    }

    private ResultActions accept(MockHttpSession session, String token, String email)
            throws Exception {
        return mvc.perform(acceptRequest(token, email).session(session));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
            acceptRequest(String token, String email) {
        return post("/api/v1/invites/accept")
                .with(csrf())
                .with(
                        request -> {
                            request.setRemoteAddr(clientIp);
                            return request;
                        })
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                        "{\"token\":\""
                                + token
                                + "\",\"displayName\":\"New Person\",\"email\":\""
                                + email
                                + "\"}");
    }

    private ResultActions register(MockHttpSession session) throws Exception {
        return mvc.perform(
                post("/webauthn/register")
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REGISTRATION));
    }

    private static boolean clearsCsrfToken(MockHttpServletResponse response) {
        return response.getHeaders("Set-Cookie").stream()
                .filter(cookie -> cookie.startsWith("XSRF-TOKEN="))
                .reduce((first, last) -> last)
                .map(cookie -> cookie.contains("Max-Age=0"))
                .orElse(false);
    }

    private String withoutInstance(String body) {
        return body.replaceAll("\"instance\":\"[^\"]*\"", "");
    }

    private Instant usedAt() {
        return TestHousehold.call(
                household,
                () ->
                        jdbc.sql("select max(used_at) from invitations")
                                .query(Instant.class)
                                .optional()
                                .orElse(null));
    }

    private long invitationCount() {
        return TestHousehold.call(
                household,
                () -> jdbc.sql("select count(*) from invitations").query(Long.class).single());
    }

    private static int rnd() {
        return ThreadLocalRandom.current().nextInt(0, 255);
    }
}
