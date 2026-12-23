package com.rankedfinance;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

import com.rankedfinance.auth.Roles;
import com.rankedfinance.user.CurrentHouseholdFilter;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.PersonPrincipal;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.User;
import com.rankedfinance.user.UserRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * The install's owner (and other people) for tests. A real passkey sign-in can't run in MockMvc, so
 * requests sign in with the same principal a passkey sign-in produces (see OwnerSignIn).
 *
 * <p>The role a request carries here is only where it starts: CurrentHouseholdFilter reads the
 * person's real role from {@code household_members} on every request, so the database decides.
 */
public final class TestOwner {

    public static final String EMAIL = "owner@example.com";

    /** Lets inHousehold know who the request signs in as. */
    private static final String PERSON_ATTRIBUTE = TestOwner.class.getName() + ".person";

    private TestOwner() {}

    /**
     * Creates the owner row with no household, and returns its id. Only for tests about a person
     * with no household: household data (accounts, transactions, ...) needs one, so use {@link
     * #create(JdbcClient)} everywhere else.
     */
    public static UUID createWithoutHousehold(UserRepository users) {
        return users.createOwner(EMAIL, "Owner").id();
    }

    /**
     * Creates the owner with a household of their own (admin, and current), as first-run setup
     * does, and returns the owner's id. Requests through MockMvc need the household.
     */
    public static UUID create(JdbcClient jdbc) {
        return createPerson(jdbc, EMAIL, "Owner");
    }

    /** Creates another person, admin of a household of their own, and returns their id. */
    public static UUID createPerson(JdbcClient jdbc, String email, String displayName) {
        // A plain insert: UserRepository.createOwner allows only the install's first user.
        jdbc.sql("insert into users (id, email, display_name) values (:id, :email, :name)")
                .param("id", UUID.randomUUID())
                .param("email", email)
                .param("name", displayName)
                .update();
        User user = new UserRepository(jdbc).findByEmail(email).orElseThrow();
        UUID household = new HouseholdRepository(jdbc).create(displayName + "'s household", "USD");
        new MembershipRepository(jdbc).add(household, user.id(), Role.ADMIN);
        new UserRepository(jdbc).setCurrentHousehold(user.id(), household);
        return user.id();
    }

    /**
     * Creates a person who is only a member of {@code householdId} (their current one), with no
     * household of their own, and returns their id.
     */
    public static UUID addMember(
            JdbcClient jdbc, UUID householdId, String email, String displayName) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into users (id, email, display_name) values (:id, :email, :name)")
                .param("id", id)
                .param("email", email)
                .param("name", displayName)
                .update();
        new MembershipRepository(jdbc).add(householdId, id, Role.MEMBER);
        new UserRepository(jdbc).setCurrentHousehold(id, householdId);
        return id;
    }

    /** The person's current household. */
    public static UUID householdOf(JdbcClient jdbc, UUID userId) {
        return new UserRepository(jdbc).currentHouseholdId(userId).orElseThrow();
    }

    /** Sets the time zone of the person's current household, the one that decides "today". */
    public static void setTimeZone(JdbcClient jdbc, UUID userId, String zone) {
        new HouseholdRepository(jdbc).setTimeZone(householdOf(jdbc, userId), zone);
    }

    /** The time zone of the person's current household. */
    public static java.time.ZoneId timeZone(JdbcClient jdbc, UUID userId) {
        return new HouseholdRepository(jdbc).timeZone(householdOf(jdbc, userId));
    }

    /** Makes a MockMvc request as a signed-in admin. */
    public static RequestPostProcessor asAdmin(UUID id, String email) {
        return as(id, email, Roles.ADMIN);
    }

    /** Makes a MockMvc request as a signed-in member. */
    public static RequestPostProcessor asMember(UUID id, String email) {
        return as(id, email, Roles.MEMBER);
    }

    /** Makes a MockMvc request as a signed-in guest. */
    public static RequestPostProcessor asGuest(UUID id, String email) {
        return as(id, email, Roles.GUEST);
    }

    /**
     * Makes the request in this household, as if the person had switched to it in this session. The
     * person must still be a member, or the request gets 403. Use it after {@code asAdmin}, {@code
     * asMember} or {@code asGuest}: the session remembers the household for that person.
     */
    public static RequestPostProcessor inHousehold(UUID householdId) {
        return request -> {
            if (!(request.getAttribute(PERSON_ATTRIBUTE) instanceof UUID person)) {
                throw new IllegalStateException("use inHousehold after asAdmin/asMember/asGuest");
            }
            CurrentHouseholdFilter.remember(request.getSession(true), person, householdId);
            return request;
        };
    }

    private static RequestPostProcessor as(UUID id, String email, String role) {
        RequestPostProcessor signIn =
                authentication(
                        UsernamePasswordAuthenticationToken.authenticated(
                                new PersonPrincipal(id, email),
                                null,
                                List.of(new SimpleGrantedAuthority(Roles.authority(role)))));
        return request -> {
            request.setAttribute(PERSON_ATTRIBUTE, id);
            return signIn.postProcessRequest(request);
        };
    }
}
