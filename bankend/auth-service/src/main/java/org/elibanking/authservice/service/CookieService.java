package org.elibanking.authservice.service;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.elibanking.authservice.config.AuthProperties;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;

/**
 * Builds the {@code Set-Cookie} headers for the cookie-based auth transport (migration #1) and reads the refresh
 * token back from the request. The refresh token itself is still the existing opaque, server-hashed, rotating token
 * (see {@link OpaqueTokenService} / {@link AuthService}); only its transport changes — it now travels in an HttpOnly
 * cookie and is never returned in JSON.
 *
 * <p>Cookie contract (shared verbatim with the frontend):
 * <ul>
 *   <li>{@code refresh_token}: HttpOnly, SameSite=Strict, Path=/api/v1/auth, Secure in prod, Max-Age = refresh TTL.
 *       Only sent to the auth endpoints, so Strict is safe and keeps it off every other request.</li>
 *   <li>{@code XSRF-TOKEN}: readable by JS (NOT HttpOnly) so the SPA can echo it back in the {@code X-XSRF-TOKEN}
 *       header for the double-submit check. SameSite=Strict, Path=/ , Secure in prod.</li>
 * </ul>
 *
 * <p>SameSite=Strict choice: in dev the SPA (http://localhost:3000 or :5173) and the gateway (http://localhost:8080)
 * are the <em>same site</em> — SameSite keys on scheme + registrable domain ("localhost"), ports are ignored — so
 * Strict cookies are sent on the SPA's fetch/XHR calls. In prod the SPA and API are expected to share a registrable
 * domain (e.g. app.example.com → api.example.com), which is also same-site. Strict therefore works for the normal
 * flow while blocking the cookie on cross-site top-level navigations, the strongest CSRF posture.
 */
@Service
@RequiredArgsConstructor
public class CookieService {

    public static final String REFRESH_COOKIE = "refresh_token";
    public static final String CSRF_COOKIE = "XSRF-TOKEN";
    /** Refresh cookie is scoped to the auth endpoints only (login/refresh/logout live here). */
    public static final String REFRESH_PATH = "/api/v1/auth";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AuthProperties props;

    /** HttpOnly, rotating refresh token cookie. Max-Age tracks the existing refresh-token TTL. */
    public ResponseCookie refreshCookie(String rawRefreshToken) {
        return base(REFRESH_COOKIE, rawRefreshToken)
                .httpOnly(true)
                .path(REFRESH_PATH)
                .maxAge(props.refreshTokenTtl())
                .build();
    }

    /** Non-HttpOnly CSRF cookie for the double-submit pattern. Lives for the same window as the refresh token. */
    public ResponseCookie csrfCookie(String token) {
        return base(CSRF_COOKIE, token)
                .httpOnly(false)
                .path("/")
                .maxAge(props.refreshTokenTtl())
                .build();
    }

    /** Clears the refresh cookie (Max-Age=0) on the same name/path, so the browser drops it. */
    public ResponseCookie clearRefreshCookie() {
        return base(REFRESH_COOKIE, "")
                .httpOnly(true)
                .path(REFRESH_PATH)
                .maxAge(Duration.ZERO)
                .build();
    }

    /** Reads the raw refresh token from the {@code refresh_token} cookie, or null if absent. */
    public String readRefreshToken(HttpServletRequest request) {
        return readCookie(request, REFRESH_COOKIE);
    }

    /** Reads the CSRF cookie value, or null if absent. */
    public String readCsrfCookie(HttpServletRequest request) {
        return readCookie(request, CSRF_COOKIE);
    }

    /** A fresh, URL-safe random CSRF token. */
    public String newCsrfToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private ResponseCookie.ResponseCookieBuilder base(String name, String value) {
        return ResponseCookie.from(name, value)
                .secure(props.cookieSecure())
                .sameSite("Strict");
    }

    private static String readCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                String value = cookie.getValue();
                return value == null || value.isBlank() ? null : value;
            }
        }
        return null;
    }
}
