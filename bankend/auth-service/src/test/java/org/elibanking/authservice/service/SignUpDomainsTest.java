package org.elibanking.authservice.service;

import org.elibanking.authservice.config.AuthProperties;
import org.elibanking.authservice.dto.RegisterRequest;
import org.elibanking.authservice.entity.User;
import org.elibanking.authservice.exception.AuthException;
import org.elibanking.authservice.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** The public demo accepts only its made-up emails. A normal bank accepts every email. */
class SignUpDomainsTest {

    private final UserRepository users = mock(UserRepository.class);

    @ParameterizedTest
    @ValueSource(strings = {"person@gmail.com", "x@evil-visitor.elipay.example", "x@visitor.elipay.example.com", "x@sub.visitor.elipay.example"})
    void theDemoRefusesARealEmail(String email) {
        AuthException refused = assertThrows(AuthException.class, () -> service(List.of("visitor.elipay.example")).register(request(email)));
        assertEquals(HttpStatus.FORBIDDEN, refused.getStatus());
        verify(users, never()).save(any(User.class));
    }

    @Test
    void theDemoAcceptsItsOwnEmails() {
        assertDoesNotThrow(() -> service(List.of("demo.elipay.example", "visitor.elipay.example")).register(request("Visitor-1@Visitor.elipay.example")));
    }

    @Test
    void withoutAListEveryEmailCanSignUp() {
        assertDoesNotThrow(() -> service(List.of()).register(request("person@gmail.com")));
    }

    private static RegisterRequest request(String email) {
        return new RegisterRequest("Visitor", email, "Secret123");
    }

    private AuthService service(List<String> domains) {
        AuthProperties props = new AuthProperties(null, "test", null, null, Duration.ofMinutes(10), null, null,
                null, null, null, null, null, false, domains, null);
        return new AuthService(users, mock(PasswordEncoder.class), mock(OpaqueTokenService.class),
                mock(EmailCodeService.class), mock(JwtService.class),
                mock(AuthEventPublisher.class), mock(LoginAttempts.class), mock(PasswordCheckService.class), props);
    }
}
