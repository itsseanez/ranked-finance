package com.rankedfinance.auth;

import com.rankedfinance.user.PersonPrincipal;
import com.rankedfinance.user.UserRepository;
import java.util.List;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/**
 * Turns a successful passkey sign-in, which names the person by email, into the signed-in person
 * with their id (see SecurityConfig). It grants no role: the role belongs to a household, and
 * CurrentHouseholdFilter reads it from the database on every request instead of freezing it into
 * the 30-day session.
 */
@Component
public class OwnerSignIn {

    private final UserRepository users;

    OwnerSignIn(UserRepository users) {
        this.users = users;
    }

    public Authentication signedIn(String email) {
        return users.findByEmail(email)
                .map(
                        user ->
                                UsernamePasswordAuthenticationToken.authenticated(
                                        new PersonPrincipal(user.id(), email), null, List.of()))
                .orElseThrow(() -> new BadCredentialsException("no user with that email"));
    }
}
