package com.rankedfinance;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

import com.rankedfinance.auth.Roles;
import com.rankedfinance.households.HouseholdRepository;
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

    /** The session attribute that holds the current household (CurrentHouseholdFilter). */
    private static final String HOUSEHOLD_ATTRIBUTE = "householdId";

    private TestOwner() {}

    /** Creates the owner row, with no household, and returns its id. */
    public static UUID create(UserRepository users) {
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
        UUID household =
                new HouseholdRepository(jdbc)
                        .create(displayName + "'s household", user.homeCurrency());
        new MembershipRepository(jdbc).add(household, user.id(), Role.ADMIN);
        new UserRepository(jdbc).setCurrentHousehold(user.id(), household);
        return user.id();
    }

    /** The person's current household. */
    public static UUID householdOf(JdbcClient jdbc, UUID userId) {
        return new UserRepository(jdbc).currentHouseholdId(userId).orElseThrow();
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
     * person must still be a member, or the request gets 403.
     */
    public static RequestPostProcessor inHousehold(UUID householdId) {
        return request -> {
            request.getSession(true).setAttribute(HOUSEHOLD_ATTRIBUTE, householdId);
            return request;
        };
    }

    private static RequestPostProcessor as(UUID id, String email, String role) {
        return authentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        new PersonPrincipal(id, email),
                        null,
                        List.of(new SimpleGrantedAuthority(Roles.authority(role)))));
    }
}
