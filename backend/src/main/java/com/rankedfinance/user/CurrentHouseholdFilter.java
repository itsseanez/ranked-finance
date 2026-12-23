package com.rankedfinance.user;

import com.rankedfinance.errors.ApiProblems;
import com.rankedfinance.errors.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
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
 *       and controllers get a {@link CurrentUser} with the household and role.
 *   <li>Membership gone: the session (and the last-used household) moves to another of the person's
 *       households, or to none, and this request gets 403 {@code household_access_ended}.
 *   <li>No household at all: only the endpoints that create or join one, {@code GET /api/v1/me},
 *       passkeys and sign-out work; the rest get 409 {@code no_household}.
 *   <li>The person's row is gone: 401, and the session ends.
 * </ul>
 *
 * Not a bean on purpose: Spring Boot would also register a Filter bean as a plain servlet filter
 * that runs before sign-in. SecurityConfig creates it.
 */
public class CurrentHouseholdFilter extends OncePerRequestFilter {

    /** The session attribute holding the current household's id. */
    public static final String SESSION_ATTRIBUTE = "householdId";

    /** The request attribute CurrentUserArgumentResolver reads. */
    static final String CURRENT_USER_ATTRIBUTE = CurrentUser.class.getName();

    /** What a person with no household may still do. */
    private static final RequestMatcher WITHOUT_HOUSEHOLD =
            new OrRequestMatcher(
                    path(HttpMethod.GET, "/api/v1/me"),
                    path(HttpMethod.POST, "/api/v1/households"),
                    path(HttpMethod.POST, "/api/v1/households/current"),
                    path(HttpMethod.POST, "/api/v1/invites/accept"),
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
                chain.doFilter(request, response);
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
        UUID remembered = session == null ? null : (UUID) session.getAttribute(SESSION_ATTRIBUTE);
        UUID household =
                remembered != null ? remembered : users.currentHouseholdId(personId).orElse(null);
        if (household != null) {
            Optional<Role> role = memberships.role(household, personId);
            if (role.isPresent()) {
                if (remembered == null) {
                    request.getSession().setAttribute(SESSION_ATTRIBUTE, household);
                }
                return new Member(household, role.get());
            }
        }
        if (users.findById(personId).isEmpty()) {
            return new PersonGone();
        }
        List<MembershipRepository.Membership> left = memberships.householdsOf(personId);
        UUID fallback = left.isEmpty() ? null : left.getFirst().householdId();
        if (household != null || fallback != null) {
            users.setCurrentHousehold(personId, fallback);
        }
        if (fallback == null) {
            if (session != null) {
                session.removeAttribute(SESSION_ATTRIBUTE);
            }
        } else {
            request.getSession().setAttribute(SESSION_ATTRIBUTE, fallback);
        }
        if (household != null) {
            return new AccessEnded();
        }
        return fallback == null ? new NoHousehold() : new Member(fallback, left.getFirst().role());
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

    private static RequestMatcher path(HttpMethod method, String pattern) {
        return PathPatternRequestMatcher.withDefaults().matcher(method, pattern);
    }
}
