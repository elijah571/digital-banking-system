package org.elibanking.authservice.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.authservice.config.AuthProperties;
import org.elibanking.authservice.dto.*;
import org.elibanking.authservice.entity.AuthToken;
import org.elibanking.authservice.entity.TokenType;
import org.elibanking.authservice.entity.User;
import org.elibanking.authservice.exception.AuthException;
import org.elibanking.authservice.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    /** Generic answers so the API never reveals whether an email is registered. */
    public static final String RESEND_MESSAGE = "If this email is waiting to be confirmed, a new code is on its way. You can get 5 codes an hour.";
    private static final String WRONG_CODE = "This code is wrong or expired. Check it, or ask for a new one.";
    public static final String FORGOT_MESSAGE = "If the email is registered, a password reset link has been sent.";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final OpaqueTokenService tokenService;
    private final EmailCodeService emailCodes;
    private final JwtService jwtService;
    private final AuthEventPublisher events;
    private final LoginAttempts attempts;
    private final PasswordCheckService passwordChecks;
    private final AuthProperties props;

    /** BCrypt hash of a random value, compared against when the email is unknown so login timing does not leak it. */
    private String dummyHash;

    @Transactional
    public UserResponse register(RegisterRequest request) {
        String email = normalize(request.email());
        requireAllowedDomain(email);
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new AuthException(HttpStatus.CONFLICT, "An account with this email already exists");
        }
        User user = new User();
        user.setFullName(request.fullName().trim());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        userRepository.save(user);

        sendVerification(user);
        log.info("Registered user {}", user.getId());
        return UserResponse.from(user);
    }

    /** Every refusal has the same words, so it does not tell who is registered. A wrong try is saved, so it counts. */
    @Transactional(noRollbackFor = AuthException.class)
    public void verifyEmail(VerifyEmailRequest request) {
        User user = userRepository.findByEmailIgnoreCase(normalize(request.email()))
                .filter(u -> !u.isEmailVerified() && u.isEnabled())
                .filter(u -> emailCodes.accept(u, request.code()))
                .orElseThrow(() -> new AuthException(HttpStatus.BAD_REQUEST, WRONG_CODE));
        user.setEmailVerified(true);
        events.emailVerified(user);
        log.info("Email verified for user {}", user.getId());
    }

    @Transactional
    public void resendVerification(String email) {
        userRepository.findByEmailIgnoreCase(normalize(email))
                .filter(u -> !u.isEmailVerified() && u.isEnabled())
                .ifPresent(this::sendVerification);
    }

    @Transactional
    public IssuedTokens login(LoginRequest request, String ip) {
        String email = normalize(request.email());
        attempts.count(email, ip);
        Optional<User> found = userRepository.findByEmailIgnoreCase(email);
        String hash = found.map(User::getPasswordHash).orElseGet(this::dummyHash);
        if (!passwordEncoder.matches(request.password(), hash) || found.isEmpty()) {
            throw new AuthException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        attempts.forget(email, ip);
        User user = found.get();
        if (!user.isEnabled()) {
            throw new AuthException(HttpStatus.FORBIDDEN, "This account has been disabled. Contact support.");
        }
        if (!user.isEmailVerified()) {
            throw new AuthException(HttpStatus.FORBIDDEN,
                    "Email not verified. Enter the 6-digit code that we emailed you.");
        }
        log.info("User {} logged in", user.getId());
        return issueTokens(user);
    }

    /** Rotates the refresh token. Re-using an already used token revokes every session of that user (likely theft). */
    @Transactional(noRollbackFor = AuthException.class)
    public IssuedTokens refresh(String rawRefreshToken) {
        AuthToken token = tokenService.find(rawRefreshToken, TokenType.REFRESH)
                .orElseThrow(() -> new AuthException(HttpStatus.UNAUTHORIZED, "Invalid refresh token"));
        User user = token.getUser();
        if (token.getUsedAt() != null) {
            log.warn("Refresh token reuse detected for user {} — revoking all sessions", user.getId());
            tokenService.revokeAll(user, TokenType.REFRESH);
            throw new AuthException(HttpStatus.UNAUTHORIZED, "Refresh token already used; please log in again");
        }
        if (!token.isUsable() || !user.isEnabled()) {
            throw new AuthException(HttpStatus.UNAUTHORIZED, "Refresh token expired; please log in again");
        }
        if (!tokenService.claim(token)) {
            // Two requests at the same moment, for example two tabs. One of them has the new session, so nothing is revoked.
            throw new AuthException(HttpStatus.UNAUTHORIZED, "Refresh token already used; please log in again");
        }
        return issueTokens(user);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        tokenService.find(rawRefreshToken, TokenType.REFRESH)
                .filter(t -> t.getUsedAt() == null)
                .ifPresent(tokenService::claim);
    }

    @Transactional
    public void forgotPassword(String email) {
        userRepository.findByEmailIgnoreCase(normalize(email))
                .filter(User::isEnabled)
                .filter(user -> !isSharedLogin(user))
                .ifPresent(user -> {
                    tokenService.revokeAll(user, TokenType.PASSWORD_RESET);
                    String token = tokenService.issue(user, TokenType.PASSWORD_RESET, props.passwordResetTokenTtl());
                    String link = props.passwordResetUrl() + "?token=" + token;
                    events.passwordResetRequested(user, token, link, props.passwordResetTokenTtl());
                });
    }

    /** The demo logins that everybody uses. Anybody can read their emails, so a reset link would give the login away. */
    private boolean isSharedLogin(User user) {
        String domain = props.sharedLoginsDomain();
        return domain != null && !domain.isBlank() && normalize(user.getEmail()).endsWith("@" + normalize(domain));
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest request, String ip) {
        User user = tokenService.consume(request.token(), TokenType.PASSWORD_RESET);
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        // The user proved they control the inbox, so the email counts as verified.
        user.setEmailVerified(true);
        tokenService.revokeAll(user, TokenType.REFRESH);
        attempts.forget(normalize(user.getEmail()), ip);
        events.passwordChanged(user);
        log.info("Password reset for user {}", user.getId());
    }

    /** Counted like the password check of a PIN change, so a stolen session cannot be used to guess the password. */
    @Transactional(noRollbackFor = AuthException.class)
    public void changePassword(String userId, ChangePasswordRequest request) {
        User user = getUser(userId);
        if (!passwordChecks.verify(userId, request.currentPassword(), userId)) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "Current password is incorrect");
        }
        if (request.newPassword().equals(request.currentPassword())) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "The new password is the same as the old one");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        tokenService.revokeAll(user, TokenType.REFRESH);
        events.passwordChanged(user);
    }

    @Transactional(readOnly = true)
    public UserResponse me(String userId) {
        return UserResponse.from(getUser(userId));
    }

    private User getUser(String userId) {
        if (userId == null) {
            throw new AuthException(HttpStatus.UNAUTHORIZED, "Not authenticated");
        }
        return userRepository.findById(userId)
                .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "User not found"));
    }

    private IssuedTokens issueTokens(User user) {
        String access = jwtService.issueAccessToken(user);
        String refresh = tokenService.issue(user, TokenType.REFRESH, props.refreshTokenTtl());
        TokenResponse body = new TokenResponse(access, "Bearer", jwtService.accessTokenTtlSeconds(), UserResponse.from(user));
        return new IssuedTokens(body, refresh);
    }

    private void sendVerification(User user) {
        emailCodes.issue(user).ifPresent(code -> events.verificationRequested(user, code, props.verificationCodeTtl()));
    }

    private void requireAllowedDomain(String email) {
        var allowed = props.signUpDomains();
        if (allowed != null && !allowed.isEmpty() && !allowed.contains(email.substring(email.lastIndexOf('@') + 1))) {
            throw new AuthException(HttpStatus.FORBIDDEN, "Creating an account is turned off on this server, because it cannot send emails. Use one of the demo logins.");
        }
    }

    private String dummyHash() {
        if (dummyHash == null) {
            dummyHash = passwordEncoder.encode(java.util.UUID.randomUUID().toString());
        }
        return dummyHash;
    }

    private static String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
