package com.rankedfinance.config;

import com.rankedfinance.auth.FirstRunSetup;
import com.rankedfinance.auth.InviteRegistration;
import com.rankedfinance.auth.LastPasskeyGuard;
import com.rankedfinance.auth.OwnerSignIn;
import com.rankedfinance.auth.Roles;
import com.rankedfinance.errors.ProblemSecurityHandlers;
import com.rankedfinance.user.CurrentHouseholdFilter;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.authentication.AuthenticationEventPublisher;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationFilter;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationProvider;
import org.springframework.security.web.webauthn.management.JdbcPublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.JdbcUserCredentialRepository;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.security.web.webauthn.management.Webauthn4JRelyingPartyOperations;
import tools.jackson.databind.json.JsonMapper;

/**
 * Passkey-first sign-in (ADR 0010): no passwords, no form login, a 401 for anything
 * unauthenticated.
 */
@Configuration
public class SecurityConfig {

    private static final String WEBHOOK_PATH = "/api/v1/webhooks/plaid";

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            FirstRunSetup firstRunSetup,
            LastPasskeyGuard lastPasskeyGuard,
            InviteRegistration inviteRegistration,
            CsrfTokenRepository csrfTokens,
            SecurityContextRepository securityContexts,
            WebAuthnRelyingPartyOperations passkeyOperations,
            UserDetailsService userDetailsService,
            OwnerSignIn ownerSignIn,
            ObjectProvider<AuthenticationEventPublisher> eventPublisher,
            ProblemSecurityHandlers problems,
            UserRepository users,
            MembershipRepository memberships,
            JsonMapper json)
            throws Exception {
        AuthorizationManager<RequestAuthorizationContext> anyPerson =
                FirstRunSetup.signedInPerson();
        http.authorizeHttpRequests(
                        authorize ->
                                authorize
                                        .requestMatchers(HttpMethod.POST, "/api/v1/setup")
                                        .permitAll()
                                        // Opening an invite link: anyone, signed in or not
                                        // (InviteAcceptController decides), a guest included.
                                        // Its preview too: only a token holder learns
                                        // anything, and bad tokens count like accept's.
                                        .requestMatchers(
                                                HttpMethod.POST,
                                                "/api/v1/invites/accept",
                                                "/api/v1/invites/preview")
                                        .permitAll()
                                        // Plaid calls this with a signed body, not a session.
                                        .requestMatchers(HttpMethod.POST, WEBHOOK_PATH)
                                        .permitAll()
                                        .requestMatchers("/actuator/health")
                                        .permitAll()
                                        // Errors are forwarded to /error; without this, every
                                        // anonymous error (a CSRF 403, a 400) became an empty 401.
                                        .requestMatchers("/error")
                                        .permitAll()
                                        // Only exists in dev; see springdoc.api-docs.enabled.
                                        .requestMatchers("/v3/api-docs/**")
                                        .permitAll()
                                        // Any signed-in person, a setup session while setup
                                        // is open, or an invite session until its person exists.
                                        .requestMatchers(
                                                HttpMethod.POST,
                                                "/webauthn/register/options",
                                                "/webauthn/register")
                                        .access(
                                                AuthorizationManagers.anyOf(
                                                        firstRunSetup.passkeyRegistrationAccess(),
                                                        inviteRegistration
                                                                .passkeyRegistrationAccess()))
                                        // What every signed-in person may do, guests and people
                                        // with no household included: their passkeys, their own
                                        // profile (renaming, their photo, and About you included),
                                        // switching, creating or leaving a household.
                                        // The time-zone sync is a no-op unless an admin's.
                                        .requestMatchers(
                                                "/webauthn/**",
                                                "/api/v1/me",
                                                "/api/v1/me/time-zone",
                                                "/api/v1/me/photo",
                                                "/api/v1/me/about")
                                        .access(anyPerson)
                                        // Someone's photo: PhotoController shows it only to them
                                        // and the people they share a household with.
                                        .requestMatchers(HttpMethod.GET, "/api/v1/people/*/photo")
                                        .access(anyPerson)
                                        .requestMatchers(
                                                HttpMethod.POST,
                                                "/api/v1/households",
                                                "/api/v1/households/current",
                                                "/api/v1/household/leave")
                                        .access(anyPerson)
                                        .requestMatchers("/logout")
                                        .authenticated()
                                        // People and invites are the admin's (spec, Roles).
                                        .requestMatchers(
                                                "/api/v1/household/invites",
                                                "/api/v1/household/invites/**")
                                        .hasRole(Roles.ADMIN)
                                        // So are the household's settings, roles, removing
                                        // someone, and deleting it; anyone in it reads them.
                                        .requestMatchers(
                                                HttpMethod.PATCH,
                                                "/api/v1/household",
                                                "/api/v1/household/people/*")
                                        .hasRole(Roles.ADMIN)
                                        .requestMatchers(
                                                HttpMethod.DELETE,
                                                "/api/v1/household",
                                                "/api/v1/household/people/*")
                                        .hasRole(Roles.ADMIN)
                                        // Guests only read.
                                        .requestMatchers(SecurityConfig::isWrite)
                                        .hasAnyRole(Roles.ADMIN, Roles.MEMBER)
                                        .anyRequest()
                                        .hasAnyRole(Roles.ADMIN, Roles.MEMBER, Roles.GUEST))
                // The relying party (name, ID, origins) is the passkeyOperations bean below.
                .webAuthn(
                        passkeys ->
                                passkeys.withObjectPostProcessor(
                                                ownerPasskeySignIn(
                                                        passkeyOperations,
                                                        userDetailsService,
                                                        ownerSignIn,
                                                        eventPublisher,
                                                        problems))
                                        // Its delete button would bypass LastPasskeyGuard's rule.
                                        .disableDefaultRegistrationPage(true))
                // Right before the URL rules above, after sign-in has loaded the person, so the
                // rules see the role read from the database for this request.
                .addFilterBefore(
                        new CurrentHouseholdFilter(users, memberships, json),
                        AuthorizationFilter.class)
                // Also before the URL rules, ahead of Spring's own filter for the passkey options
                // step, which doesn't consult them.
                .addFilterBefore(inviteRegistration.optionsGuard(), AuthorizationFilter.class)
                // Same spot Spring puts WebAuthnRegistrationFilter; added first, so it runs just
                // before it.
                .addFilterAfter(lastPasskeyGuard.filter(), AuthorizationFilter.class)
                // Also just before WebAuthnRegistrationFilter, around it: an invite session's
                // registration and its join commit together.
                .addFilterAfter(inviteRegistration.filter(), AuthorizationFilter.class)
                // The SPA reads the XSRF-TOKEN cookie and sends it back in the X-XSRF-TOKEN header.
                .csrf(
                        csrf ->
                                csrf.spa()
                                        .csrfTokenRepository(csrfTokens)
                                        // The signature stands in for the token; this path only.
                                        .ignoringRequestMatchers(
                                                PathPatternRequestMatcher.withDefaults()
                                                        .matcher(HttpMethod.POST, WEBHOOK_PATH)))
                .securityContext(context -> context.securityContextRepository(securityContexts))
                // Every 401 and 403 is a problem detail with a code; the CSRF filter uses the same
                // access-denied handler.
                .exceptionHandling(
                        exceptions ->
                                exceptions
                                        .authenticationEntryPoint(problems.entryPoint())
                                        .accessDeniedHandler(
                                                problems.accessDeniedHandler(
                                                        Roles.authority(Roles.SETUP))))
                .logout(
                        logout ->
                                logout.logoutSuccessHandler(
                                        new HttpStatusReturningLogoutSuccessHandler(
                                                HttpStatus.NO_CONTENT)));
        return http.build();
    }

    /** Anything but a read: guests may only read (spec, Roles). */
    private static boolean isWrite(HttpServletRequest request) {
        String method = request.getMethod();
        return !HttpMethod.GET.matches(method) && !HttpMethod.HEAD.matches(method);
    }

    /**
     * Makes a passkey sign-in produce the person's id (OwnerSignIn) instead of Spring's WebAuthn
     * user entity. Spring hands objects a configurer builds to its ObjectPostProcessors so apps can
     * adjust them (AbstractHttpConfigurer.withObjectPostProcessor); WebAuthnConfigurer.configure()
     * passes its WebAuthnAuthenticationFilter through postProcess. Its existing authentication
     * manager isn't readable, so this builds the same one Spring does (a ProviderManager around
     * WebAuthnAuthenticationProvider, from the same passkeyOperations bean) and maps its result.
     */
    private static ObjectPostProcessor<WebAuthnAuthenticationFilter> ownerPasskeySignIn(
            WebAuthnRelyingPartyOperations passkeyOperations,
            UserDetailsService userDetailsService,
            OwnerSignIn ownerSignIn,
            ObjectProvider<AuthenticationEventPublisher> eventPublisher,
            ProblemSecurityHandlers problems) {
        // The explicit type argument is what Spring reads to call this only for that filter.
        return new ObjectPostProcessor<WebAuthnAuthenticationFilter>() {
            @Override
            public <O extends WebAuthnAuthenticationFilter> O postProcess(O filter) {
                ProviderManager passkeyCheck =
                        new ProviderManager(
                                new WebAuthnAuthenticationProvider(
                                        passkeyOperations, userDetailsService));
                eventPublisher.ifAvailable(passkeyCheck::setAuthenticationEventPublisher);
                filter.setAuthenticationManager(
                        request ->
                                ownerSignIn.signedIn(passkeyCheck.authenticate(request).getName()));
                // A refused passkey answers with a 401 problem detail, like every other 401.
                filter.setAuthenticationFailureHandler(problems.signInFailureHandler());
                return filter;
            }
        };
    }

    /**
     * The relying party: who passkeys belong to and which origins may use them. As a bean,
     * WebAuthnConfigurer uses it for registration and sign-in, and ownerPasskeySignIn reuses it.
     */
    @Bean
    WebAuthnRelyingPartyOperations passkeyOperations(
            JdbcPublicKeyCredentialUserEntityRepository userEntities,
            JdbcUserCredentialRepository credentials,
            WebAuthnProperties webAuthn) {
        return new Webauthn4JRelyingPartyOperations(
                userEntities,
                credentials,
                PublicKeyCredentialRpEntity.builder()
                        .id(webAuthn.rpId())
                        .name("Ranked Finance")
                        .build(),
                webAuthn.origins());
    }

    /**
     * The CSRF repository csrf.spa() would create, as a bean so SetupSession clears the same cookie
     * the chain checks.
     */
    @Bean
    CsrfTokenRepository csrfTokenRepository() {
        return CookieCsrfTokenRepository.withHttpOnlyFalse();
    }

    /** Spring Security's default security-context repository, shared with SetupSession. */
    @Bean
    SecurityContextRepository securityContextRepository() {
        return new DelegatingSecurityContextRepository(
                new RequestAttributeSecurityContextRepository(),
                new HttpSessionSecurityContextRepository());
    }

    @Bean
    JdbcPublicKeyCredentialUserEntityRepository passkeyUserEntities(JdbcOperations jdbc) {
        return new JdbcPublicKeyCredentialUserEntityRepository(jdbc);
    }

    @Bean
    JdbcUserCredentialRepository passkeyCredentials(JdbcOperations jdbc) {
        return new JdbcUserCredentialRepository(jdbc);
    }
}
