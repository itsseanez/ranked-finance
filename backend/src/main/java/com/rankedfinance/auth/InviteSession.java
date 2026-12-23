package com.rankedfinance.auth;

import com.rankedfinance.households.InviteService;
import com.rankedfinance.user.Role;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Component;

/**
 * An invite session, the same pattern as the setup session (ADR 0013, SetupSession): a new person
 * who opened a valid invite can register a passkey and sign out, nothing else. The session holds
 * the join to make once registration succeeds (InviteRegistration); then the person signs in with
 * the new passkey, as after setup.
 */
@Component
class InviteSession {

    /** The session attribute holding the pending join. */
    static final String SESSION_ATTRIBUTE = InviteSession.class.getName() + ".pending";

    /**
     * Who is joining which household, kept in the session until the passkey is registered.
     * Serializable because the session stores it.
     */
    record Pending(
            UUID invitationId,
            UUID householdId,
            Role role,
            byte[] tokenHash,
            String email,
            String displayName)
            implements Serializable {

        InviteService.Invitation invitation() {
            return new InviteService.Invitation(invitationId, householdId, role, tokenHash);
        }

        @Override
        public String toString() {
            return "Pending[invitationId=" + invitationId + ", householdId=" + householdId + "]";
        }
    }

    private final InviteService invites;
    private final CsrfTokenRepository csrfTokens;
    private final SecurityContextRepository securityContexts;
    private final SecurityContextHolderStrategy securityContextHolder =
            SecurityContextHolder.getContextHolderStrategy();

    InviteSession(
            InviteService invites,
            CsrfTokenRepository csrfTokens,
            SecurityContextRepository securityContexts) {
        this.invites = invites;
        this.csrfTokens = csrfTokens;
        this.securityContexts = securityContexts;
    }

    /**
     * Starts the session. The principal's name is the email the person entered, which names their
     * passkey's WebAuthn user entity, and later their user row.
     */
    void start(
            InviteService.Invitation invitation,
            String email,
            String displayName,
            HttpServletRequest request,
            HttpServletResponse response) {
        Authentication authentication =
                UsernamePasswordAuthenticationToken.authenticated(
                        email,
                        null,
                        List.of(new SimpleGrantedAuthority(Roles.authority(Roles.INVITE))));
        rotate(request, response);
        request.getSession()
                .setAttribute(
                        SESSION_ATTRIBUTE,
                        new Pending(
                                invitation.id(),
                                invitation.householdId(),
                                invitation.role(),
                                invitation.tokenHash(),
                                email,
                                displayName));
        SecurityContext context = securityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        securityContextHolder.setContext(context);
        securityContexts.saveContext(context, request, response);
    }

    /**
     * The join this request's invite session is waiting to make, if it is one and its invite is
     * still open: an invite used, revoked, expired, or given a new link since the session started
     * ends its powers.
     */
    Optional<Pending> pending(HttpServletRequest request, Authentication authentication) {
        if (authentication == null || !isInviteSession(authentication)) {
            return Optional.empty();
        }
        HttpSession session = request.getSession(false);
        return session != null && session.getAttribute(SESSION_ATTRIBUTE) instanceof Pending p
                ? Optional.of(p).filter(open -> invites.isOpen(open.invitation()))
                : Optional.empty();
    }

    /**
     * Ends the invite once the person exists: the session can't register another passkey, and its
     * ID and CSRF token rotate. The person then signs in with their passkey.
     */
    void finish(HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.removeAttribute(SESSION_ATTRIBUTE);
        }
        rotate(request, response);
    }

    /**
     * A new session ID and CSRF token, so ones planted before this step are useless after it. The
     * cleared CSRF cookie is replaced on the next response (csrf.spa()).
     */
    void rotate(HttpServletRequest request, HttpServletResponse response) {
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        csrfTokens.saveToken(null, request, response);
    }

    /**
     * Lets an invite session register a passkey while its join is still pending; once the person
     * exists, the session can't register another.
     */
    AuthorizationManager<RequestAuthorizationContext> passkeyRegistrationAccess() {
        return (authentication, context) ->
                new AuthorizationDecision(
                        pending(context.getRequest(), authentication.get()).isPresent());
    }

    static boolean isInviteSession(Authentication authentication) {
        Set<String> authorities =
                AuthorityUtils.authorityListToSet(authentication.getAuthorities());
        return authorities.contains(Roles.authority(Roles.INVITE));
    }
}
