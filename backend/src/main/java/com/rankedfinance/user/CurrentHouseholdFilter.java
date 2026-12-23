package com.rankedfinance.user;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.errors.ApiProblems;
import com.rankedfinance.errors.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.Serializable;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Puts the current household and the person's role in it on every signed-in request, read from the
 * database each time, so a removal or role change takes effect on the person's next request rather
 * than when their 30-day session ends. A servlet filter is code that runs around every request,
 * like Express middleware; SecurityConfig adds this one to Spring Security's chain right before the
 * URL rules (AuthorizationFilter), so those rules see the fresh role.
 *
 * <p>The household is the session's (attribute {@value #SESSION_ATTRIBUTE}), else the person's
 * last-used one ({@code users.current_household_id}). Then:
 *
 * <ul>
 *   <li>A member: the request gets {@code ROLE_ADMIN}, {@code ROLE_MEMBER} or {@code ROLE_GUEST},
 *       controllers get a {@link CurrentUser} with the household and role, and the rest of the
 *       request runs in {@link HouseholdContext}, so its database connections carry the household.
 *   <li>Membership gone: the session (and the last-used household) moves to another of the person's
 *       households, or to none, and this request gets 403 {@code household_access_ended}.
 *   <li>No household at all: only the endpoints that create or join one, {@code GET /api/v1/me},
 *       passkeys and sign-out work; the rest get 409 {@code no_household}.
 *   <li>The person's row is gone: 401, and the session ends.
 * </ul>
 *
 * Not a bean on purpose: Spring Boot would also register a Filter bean as a plain servlet filter
 * that runs before sign-in. SecurityConfig creates it.
 *
 * <p>Async and error dispatches skip it (OncePerRequestFilter's shouldNotFilterAsyncDispatch and
 * shouldNotFilterErrorDispatch); revisit that if an async endpoint is ever added.
 */
public class CurrentHouseholdFilter extends OncePerRequestFilter {

    /** The session attribute holding the current household and whose it is (see remember). */
    public static final String SESSION_ATTRIBUTE = "householdId";

    /** The request attribute CurrentUserArgumentResolver reads. */
    static final String CURRENT_USER_ATTRIBUTE = CurrentUser.class.getName();

    /** What a person with no household may still do. */
    private static final RequestMatcher WITHOUT_HOUSEHOLD =
            new OrRequestMatcher(
                    path(HttpMethod.GET, "/api/v1/me"),
                    // Renaming yourself needs no household.
                    path(HttpMethod.PATCH, "/api/v1/me"),
                    // Your photo, and seeing your own (anyone else's needs a shared household).
                    path(HttpMethod.PUT, "/api/v1/me/photo"),
                    path(HttpMethod.DELETE, "/api/v1/me/photo"),
                    path(HttpMethod.GET, "/api/v1/people/*/photo"),
                    // The browser's time-zone sync, a no-op without a household.
                    path(HttpMethod.PUT, "/api/v1/me/time-zone"),
                    path(HttpMethod.POST, "/api/v1/households"),
                    path(HttpMethod.POST, "/api/v1/households/current"),
                    path(HttpMethod.POST, "/api/v1/invites/accept"),
                    path(HttpMethod.POST, "/api/v1/invites/preview"),
                    path(null, "/webauthn/**"),
                    path(null, "/logout"));

    private final UserRepository users;
    private final MembershipRepository memberships;
    private final JsonMapper json;
    private final SecurityContextHolderStrategy securityContextHolder =
            SecurityContextHolder.getContextHolderStrategy();

    public CurrentHouseholdFilter(
            UserRepository users, MembershipRepository memberships, JsonMapper json) {
        this.users = users;
        this.memberships = memberships;
        this.json = json;
    }

    /** Where this request works, decided by {@link #resolve}. */
    private sealed interface Outcome {}

    private record Member(UUID householdId, Role role) implements Outcome {}

    private record NoHousehold() implements Outcome {}

    private record AccessEnded() implements Outcome {}

    private record PersonGone() implements Outcome {}

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = securityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof PersonPrincipal person)) {
            // Anonymous, or a setup session: the URL rules decide.
            chain.doFilter(request, response);
            return;
        }
        switch (resolve(person.id(), request)) {
            case Member member -> {
                signIn(
                        authentication,
                        List.of(new SimpleGrantedAuthority(member.role().authority())));
                request.setAttribute(
                        CURRENT_USER_ATTRIBUTE,
                        new CurrentUser(person.id(), member.householdId(), member.role()));
                inHousehold(member.householdId(), () -> chain.doFilter(request, response));
            }
            case NoHousehold none -> {
                signIn(authentication, List.of());
                request.setAttribute(
                        CURRENT_USER_ATTRIBUTE, new CurrentUser(person.id(), null, null));
                if (WITHOUT_HOUSEHOLD.matches(request)) {
                    chain.doFilter(request, response);
                } else {
                    ApiProblems.write(
                            response,
                            ErrorCode.NO_HOUSEHOLD,
                            "Create a household or accept an invite first.",
                            json);
                }
            }
            case AccessEnded ended ->
                    ApiProblems.write(
                            response,
                            ErrorCode.HOUSEHOLD_ACCESS_ENDED,
                            "You're no longer a member of that household.",
                            json);
            case PersonGone gone -> {
                securityContextHolder.clearContext();
                HttpSession session = request.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
                ApiProblems.write(
                        response, ErrorCode.UNAUTHENTICATED, "Sign in to continue.", json);
            }
        }
    }

    /**
     * One indexed lookup when the session's household still has this person (the usual case); the
     * rest runs only when something changed.
     */
    private Outcome resolve(UUID personId, HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        // Only this person's: someone else may have signed in on the same browser session since.
        UUID remembered =
                session != null
                                && session.getAttribute(SESSION_ATTRIBUTE) instanceof Remembered r
                                && r.personId().equals(personId)
                        ? r.householdId()
                        : null;
        UUID household =
                remembered != null ? remembered : users.currentHouseholdId(personId).orElse(null);
        if (household != null) {
            Optional<Role> role = memberships.role(household, personId);
            if (role.isPresent()) {
                if (remembered == null) {
                    remember(request.getSession(), personId, household);
                }
                return new Member(household, role.get());
            }
        }
        if (users.findById(personId).isEmpty()) {
            return new PersonGone();
        }
        Member fallback = fallback(personId, household);
        if (household != null || fallback != null) {
            users.setCurrentHousehold(personId, fallback == null ? null : fallback.householdId());
        }
        if (fallback != null) {
            remember(request.getSession(), personId, fallback.householdId());
        } else if (session != null) {
            session.removeAttribute(SESSION_ATTRIBUTE);
        }
        if (household != null) {
            return new AccessEnded();
        }
        return fallback == null ? new NoHousehold() : fallback;
    }

    /**
     * Where to go when the household is gone: the person's last-used household (chosen in another
     * tab, say) if they're still in it, else their oldest membership, else none.
     */
    private Member fallback(UUID personId, UUID ended) {
        UUID lastUsed = users.currentHouseholdId(personId).orElse(null);
        if (lastUsed != null && !lastUsed.equals(ended)) {
            Optional<Role> role = memberships.role(lastUsed, personId);
            if (role.isPresent()) {
                return new Member(lastUsed, role.get());
            }
        }
        List<MembershipRepository.Membership> left = memberships.householdsOf(personId);
        return left.isEmpty()
                ? null
                : new Member(left.getFirst().householdId(), left.getFirst().role());
    }

    /**
     * Puts the person on this request with these authorities. It's a new SecurityContext, never the
     * one loaded from the session: that object is the one the session holds, so changing it would
     * store the role in the session, which is exactly what this filter avoids.
     */
    private void signIn(Authentication signedIn, List<GrantedAuthority> authorities) {
        UsernamePasswordAuthenticationToken withRole =
                UsernamePasswordAuthenticationToken.authenticated(
                        signedIn.getPrincipal(), signedIn.getCredentials(), authorities);
        withRole.setDetails(signedIn.getDetails());
        SecurityContext context = securityContextHolder.createEmptyContext();
        context.setAuthentication(withRole);
        securityContextHolder.setContext(context);
    }

    /**
     * Makes this household the session's current one for this person. The person is stored with it,
     * so a different person signing in on the same browser session doesn't inherit it.
     */
    public static void remember(HttpSession session, UUID personId, UUID householdId) {
        session.setAttribute(SESSION_ATTRIBUTE, new Remembered(personId, householdId));
    }

    /** The rest of the chain, which may throw what a filter may. */
    private interface ChainStep {
        void run() throws IOException, ServletException;
    }

    /** Carries a checked exception out through {@link HouseholdContext#run}'s Runnable. */
    private static final class Rethrow extends RuntimeException {
        Rethrow(Exception cause) {
            super(cause);
        }
    }

    /**
     * Runs the rest of the request in the household, so every database connection it borrows
     * carries it (HouseholdDataSource). The connection is borrowed inside, so it gets the setting.
     */
    private static void inHousehold(UUID householdId, ChainStep rest)
            throws IOException, ServletException {
        try {
            HouseholdContext.run(
                    householdId,
                    () -> {
                        try {
                            rest.run();
                        } catch (IOException | ServletException e) {
                            throw new Rethrow(e);
                        }
                    });
        } catch (Rethrow e) {
            switch (e.getCause()) {
                case IOException io -> throw io;
                case ServletException servlet -> throw servlet;
                default -> throw e;
            }
        }
    }

    /** The session attribute's value. Serializable because the session stores it. */
    private record Remembered(UUID personId, UUID householdId) implements Serializable {}

    private static RequestMatcher path(HttpMethod method, String pattern) {
        return PathPatternRequestMatcher.withDefaults().matcher(method, pattern);
    }
}
