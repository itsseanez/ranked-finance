package com.rankedfinance.auth;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.errors.ApiProblems;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.households.InviteService;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Finishes an invite session (InviteSession): when the new person's passkey registration succeeds,
 * creates the person and their membership, makes the household their current one, and marks the
 * invite used, all in one transaction with the passkey's own insert. If the join can't happen (the
 * invite was used or revoked meanwhile, or the email was taken), the passkey is rolled back too and
 * the answer is {@code invite_invalid}.
 *
 * <p>Spring's WebAuthnRegistrationFilter saves the passkey through JdbcUserCredentialRepository,
 * whose JdbcTemplate joins a transaction already open on the thread, so wrapping the filter in one
 * makes both writes commit or roll back together. Its response is held back
 * (ContentCachingResponseWrapper buffers the body) until the transaction has committed.
 */
@Component
public class InviteRegistration {

    private static final RequestMatcher REGISTER =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/webauthn/register");

    private static final RequestMatcher REGISTER_OPTIONS =
            PathPatternRequestMatcher.withDefaults()
                    .matcher(HttpMethod.POST, "/webauthn/register/options");

    private final InviteSession inviteSession;
    private final InviteService invites;
    private final TransactionTemplate transactions;
    private final JsonMapper json;

    InviteRegistration(
            InviteSession inviteSession,
            InviteService invites,
            TransactionTemplate transactions,
            JsonMapper json) {
        this.inviteSession = inviteSession;
        this.invites = invites;
        this.transactions = transactions;
        this.json = json;
    }

    /** Who may register a passkey through an invite: an invite session whose join is pending. */
    public AuthorizationManager<RequestAuthorizationContext> passkeyRegistrationAccess() {
        return inviteSession.passkeyRegistrationAccess();
    }

    /**
     * Refuses to start a passkey ceremony ({@code POST /webauthn/register/options}) for an invite
     * session whose join is spent (done, or its invite used, revoked, or expired). Spring answers
     * that endpoint itself for any signed-in session, before the URL rules, so SecurityConfig adds
     * this before AuthorizationFilter, ahead of Spring's filter for it.
     */
    public Filter optionsGuard() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(
                    HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                Authentication authentication =
                        SecurityContextHolder.getContextHolderStrategy()
                                .getContext()
                                .getAuthentication();
                if (REGISTER_OPTIONS.matches(request)
                        && authentication != null
                        && InviteSession.isInviteSession(authentication)
                        && inviteSession.pending(request, authentication).isEmpty()) {
                    ApiProblems.write(response, ErrorCode.FORBIDDEN, "You can't do that.", json);
                    return;
                }
                chain.doFilter(request, response);
            }
        };
    }

    /**
     * The filter, for SecurityConfig to add after AuthorizationFilter, so it runs around Spring's
     * WebAuthnRegistrationFilter (see LastPasskeyGuard). Not a bean itself, so Spring Boot doesn't
     * also register it as a plain servlet filter that runs before sign-in.
     */
    public Filter filter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(
                    HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                Optional<InviteSession.Pending> pending =
                        REGISTER.matches(request)
                                ? inviteSession.pending(
                                        request,
                                        SecurityContextHolder.getContextHolderStrategy()
                                                .getContext()
                                                .getAuthentication())
                                : Optional.empty();
                if (pending.isEmpty()) {
                    chain.doFilter(request, response);
                    return;
                }
                register(pending.get(), request, response, chain);
            }
        };
    }

    private void register(
            InviteSession.Pending pending,
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain chain)
            throws IOException, ServletException {
        ContentCachingResponseWrapper held = new ContentCachingResponseWrapper(response);
        boolean joined;
        try {
            // In the invite's household, so marking it used passes row-level security; the
            // household is set before the transaction borrows its connection.
            joined =
                    HouseholdContext.call(
                            pending.householdId(),
                            () ->
                                    transactions.execute(
                                            status -> join(pending, request, held, chain, status)));
        } catch (Rethrow e) {
            switch (e.getCause()) {
                case IOException io -> throw io;
                case ServletException servlet -> throw servlet;
                default -> throw e;
            }
        } catch (DataIntegrityViolationException e) {
            // The email was taken between the check and the insert; rolled back.
            joined = false;
        }
        if (held.getStatus() != HttpStatus.OK.value()) {
            // Spring refused the registration itself (a 400); nothing was saved.
            held.copyBodyToResponse();
            return;
        }
        if (!joined) {
            // Through the wrapper: Spring's filter already opened the response's output stream.
            held.resetBuffer();
            ApiProblems.write(held, ErrorCode.INVITE_INVALID, InviteAcceptController.INVALID, json);
            held.copyBodyToResponse();
            return;
        }
        inviteSession.finish(request, response);
        held.copyBodyToResponse();
    }

    /** Runs the registration, then the join if it succeeded; false (rolled back) if refused. */
    private boolean join(
            InviteSession.Pending pending,
            HttpServletRequest request,
            ContentCachingResponseWrapper held,
            FilterChain chain,
            org.springframework.transaction.TransactionStatus status) {
        try {
            chain.doFilter(request, held);
        } catch (IOException | ServletException e) {
            throw new Rethrow(e);
        }
        if (held.getStatus() != HttpStatus.OK.value()) {
            status.setRollbackOnly();
            return false;
        }
        try {
            invites.joinAsNewPerson(pending.invitation(), pending.email(), pending.displayName());
            return true;
        } catch (InviteService.InviteUnavailableException e) {
            status.setRollbackOnly();
            return false;
        }
    }

    /** Carries a checked exception out through the transaction callback. */
    private static final class Rethrow extends RuntimeException {
        Rethrow(Exception cause) {
            super(cause);
        }
    }
}
