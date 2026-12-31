package org.elibanking.authservice.service;

import org.elibanking.authservice.config.AuthProperties;
import org.elibanking.authservice.entity.TokenType;
import org.elibanking.authservice.entity.User;
import org.elibanking.authservice.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Everybody can read the emails of the shared demo logins, so a password reset of one of them would lock the others out. */
class SharedLoginsResetTest {

    private static final String SHARED = "demo.elipay.example";

    private final UserRepository users = mock(UserRepository.class);
    private final OpaqueTokenService tokens = mock(OpaqueTokenService.class);
    private final AuthEventPublisher events = mock(AuthEventPublisher.class);

    @Test
    void aSharedLoginGetsNoResetLink() {
        forgot("Ada@Demo.elipay.example", SHARED);
        verifyNoInteractions(tokens, events);
    }

    @Test
    void aPersonWhoSignedUpGetsOne() {
        forgot("person@gmail.com", SHARED);
        verify(events).passwordResetRequested(any(User.class), any(), any(), any());
    }

    @Test
    void aSimilarDomainIsNotShared() {
        forgot("person@not-demo.elipay.example", SHARED);
        verify(events).passwordResetRequested(any(User.class), any(), any(), any());
    }

    @Test
    void withoutADemoEverybodyGetsOne() {
        forgot("ada@demo.elipay.example", "");
        verify(events).passwordResetRequested(any(User.class), any(), any(), any());
    }

    private void forgot(String email, String sharedDomain) {
        User user = new User();
        user.setEmail(email);
        user.setEnabled(true);
        when(users.findByEmailIgnoreCase(any())).thenReturn(Optional.of(user));
        when(tokens.issue(any(), eq(TokenType.PASSWORD_RESET), any())).thenReturn("token");
        AuthProperties props = new AuthProperties(null, "test", null, null, null, Duration.ofMinutes(30), "http://localhost/reset-password",
                null, null, null, null, null, false, List.of(), sharedDomain);
        new AuthService(users, mock(PasswordEncoder.class), tokens, mock(EmailCodeService.class), mock(JwtService.class), events,
                mock(LoginAttempts.class), mock(PasswordCheckService.class), props)
                .forgotPassword(email);
    }
}
