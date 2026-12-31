package org.elibanking.authservice.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.elibanking.authservice.dto.*;
import org.elibanking.authservice.exception.AuthException;
import org.elibanking.authservice.service.AuthService;
import org.elibanking.authservice.service.CookieService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "Register, verify email, login, refresh, logout, password reset")
public class AuthController {

    /** Set by the gateway, which removes what the client sends. */
    private static final String CLIENT_IP = "X-Client-Ip";

    private final AuthService authService;
    private final CookieService cookieService;

    @PostMapping("/register")
    @SecurityRequirements
    @Operation(summary = "Register a new user",
            description = "Creates a USER account and emails a verification link (valid 24 h). Login is refused until the email is verified.")
    @ApiResponse(responseCode = "201", description = "Registered — check your inbox")
    @ApiResponse(responseCode = "400", description = "Validation failed (weak password, invalid email…)",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "Email already registered",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request));
    }

    @PostMapping("/verify-email")
    @SecurityRequirements
    @Operation(summary = "Confirm the email with the 6-digit code",
            description = "The code comes by email after registering. It lasts 10 minutes and has 5 tries.")
    @ApiResponse(responseCode = "200", description = "Email confirmed; the user can log in")
    @ApiResponse(responseCode = "400", description = "The code is wrong, used or expired",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    public MessageResponse verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
        authService.verifyEmail(request);
        return new MessageResponse("Your email is confirmed. You can sign in now.");
    }

    @PostMapping("/resend-verification")
    @SecurityRequirements
    @Operation(summary = "Send a new code",
            description = "Always returns 200 with the same message, so it cannot be used to discover registered emails. Nothing is sent within 30 seconds of the last code, or after 5 codes in an hour.")
    public MessageResponse resendVerification(@Valid @RequestBody EmailRequest request) {
        authService.resendVerification(request.email());
        return new MessageResponse(AuthService.RESEND_MESSAGE);
    }

    @PostMapping("/login")
    @SecurityRequirements
    @Operation(summary = "Log in",
            description = "Returns a JWT access token in the body (send it as `Authorization: Bearer <token>`). The rotating "
                    + "refresh token is set as the HttpOnly `refresh_token` cookie, and a readable `XSRF-TOKEN` cookie is set "
                    + "for the CSRF double-submit. The refresh token is never in the JSON body.")
    @ApiResponse(responseCode = "200", description = "Logged in")
    @ApiResponse(responseCode = "429", description = "Too many wrong passwords. `Retry-After` says when to try again")
    @ApiResponse(responseCode = "401", description = "Wrong email or password",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Email not verified, or account disabled",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request,
                                               @Parameter(hidden = true) @RequestHeader(name = CLIENT_IP, required = false) String ip) {
        return withAuthCookies(authService.login(request, ip));
    }

    @PostMapping("/refresh")
    @SecurityRequirements
    @Operation(summary = "Get a new access token",
            description = "Reads the rotating refresh token from the `refresh_token` cookie, rotates it (new `refresh_token` "
                    + "cookie), and returns a new access token in the body. Each refresh token works once; reuse revokes the "
                    + "whole family.")
    @ApiResponse(responseCode = "200", description = "New tokens")
    @ApiResponse(responseCode = "401", description = "Refresh token missing, invalid, expired or already used",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<TokenResponse> refresh(HttpServletRequest httpRequest) {
        String rawRefreshToken = cookieService.readRefreshToken(httpRequest);
        if (rawRefreshToken == null) {
            throw new AuthException(HttpStatus.UNAUTHORIZED, "Missing refresh token cookie");
        }
        return withAuthCookies(authService.refresh(rawRefreshToken));
    }

    @PostMapping("/logout")
    @SecurityRequirements
    @Operation(summary = "Log out",
            description = "Revokes the refresh token read from the `refresh_token` cookie and clears the cookie. "
                    + "The access token simply expires. Returns 204 whether or not a valid cookie was present.")
    @ApiResponse(responseCode = "204", description = "Logged out; refresh cookie cleared")
    public ResponseEntity<Void> logout(HttpServletRequest httpRequest) {
        String rawRefreshToken = cookieService.readRefreshToken(httpRequest);
        if (rawRefreshToken != null) {
            authService.logout(rawRefreshToken);
        }
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookieService.clearRefreshCookie().toString())
                .build();
    }

    /** Attaches the HttpOnly refresh_token cookie and the readable XSRF-TOKEN cookie to a login/refresh response. */
    private ResponseEntity<TokenResponse> withAuthCookies(IssuedTokens issued) {
        ResponseCookie refresh = cookieService.refreshCookie(issued.rawRefreshToken());
        ResponseCookie csrf = cookieService.csrfCookie(cookieService.newCsrfToken());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refresh.toString())
                .header(HttpHeaders.SET_COOKIE, csrf.toString())
                .body(issued.body());
    }

    @PostMapping("/forgot-password")
    @SecurityRequirements
    @Operation(summary = "Request a password reset email",
            description = "Emails a reset token (valid 30 min). Always returns 200 with the same message.")
    public MessageResponse forgotPassword(@Valid @RequestBody EmailRequest request) {
        authService.forgotPassword(request.email());
        return new MessageResponse(AuthService.FORGOT_MESSAGE);
    }

    @PostMapping("/reset-password")
    @SecurityRequirements
    @Operation(summary = "Set a new password with the emailed token",
            description = "Also logs the user out everywhere (all refresh tokens are revoked).")
    @ApiResponse(responseCode = "200", description = "Password changed")
    @ApiResponse(responseCode = "400", description = "Token invalid/expired, or weak password",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public MessageResponse resetPassword(@Valid @RequestBody ResetPasswordRequest request,
                                         @Parameter(hidden = true) @RequestHeader(name = CLIENT_IP, required = false) String ip) {
        authService.resetPassword(request, ip);
        return new MessageResponse("Password has been reset. You can now log in.");
    }

    @GetMapping("/me")
    @Operation(summary = "Current user profile")
    @ApiResponse(responseCode = "200", description = "The logged-in user")
    @ApiResponse(responseCode = "401", description = "Missing or invalid access token")
    public UserResponse me(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        return authService.me(jwt.getSubject());
    }

    @PostMapping("/change-password")
    @Operation(summary = "Change password (logged in)", description = "Requires the current password. Logs out all other sessions.")
    @ApiResponse(responseCode = "200", description = "Password changed")
    @ApiResponse(responseCode = "400", description = "Current password wrong, or new password too weak",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public MessageResponse changePassword(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                          @Valid @RequestBody ChangePasswordRequest request) {
        authService.changePassword(jwt.getSubject(), request);
        return new MessageResponse("Password changed");
    }
}
