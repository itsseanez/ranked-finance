package com.rankedfinance.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.PersonPrincipal;
import com.rankedfinance.user.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;

// A passkey sign-in names the owner by email; controllers need their id.
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, UserRepository.class, OwnerSignIn.class})
class OwnerSignInTest {

    @Autowired UserRepository users;
    @Autowired OwnerSignIn ownerSignIn;

    @Test
    void mapsTheOwnersEmailToTheirId() {
        UUID id = TestOwner.createWithoutHousehold(users);

        Authentication authentication = ownerSignIn.signedIn(TestOwner.EMAIL);

        assertThat(authentication.isAuthenticated()).isTrue();
        assertThat(authentication.getPrincipal())
                .isEqualTo(new PersonPrincipal(id, TestOwner.EMAIL));
        // Spring's passkey registration finds the user entity by this name.
        assertThat(authentication.getName()).isEqualTo(TestOwner.EMAIL);
        // No role in the session: CurrentHouseholdFilter reads it from the database per request.
        assertThat(authentication.getAuthorities()).isEmpty();
    }

    @Test
    void unknownEmailIsRefused() {
        TestOwner.createWithoutHousehold(users);

        assertThatThrownBy(() -> ownerSignIn.signedIn("stranger@example.com"))
                .isInstanceOf(BadCredentialsException.class);
    }
}
