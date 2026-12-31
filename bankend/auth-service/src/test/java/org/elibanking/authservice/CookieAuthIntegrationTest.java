package org.elibanking.authservice;

import org.elibanking.common.testsupport.TestServiceKeys;
import jakarta.servlet.http.Cookie;
import org.elibanking.authservice.entity.Role;
import org.elibanking.authservice.entity.User;
import org.elibanking.authservice.repository.UserRepository;
import org.elibanking.authservice.service.Concurrently;
import org.elibanking.authservice.service.CookieService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cookie-based auth transport (migration #1) + the refresh-token rotation / reuse-detection it wraps (#19), exercised
 * end-to-end against auth-service with real MySQL / Kafka / Redis (Testcontainers, needs Docker).
 *
 * <p>Scope note: the CSRF double-submit + Origin allowlist is enforced at the API-GATEWAY, the single entry point
 * (see {@code CsrfValidationFilter} and its gateway test). auth-service itself only sets/reads/clears the cookies, so
 * the "missing CSRF header is rejected" scenario is covered by the gateway test, not here.
 */
@SpringBootTest(properties = {
        "auth.private-key=" + TestServiceKeys.LOGIN,
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS,
        "auth.admin-email=",
        "auth.admin-password=",
        "auth.cookie-secure=false"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CookieAuthIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9";

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JdbcTemplate jdbc;

    @Test
    void validLoginReturnsAccessJsonAndSetsHttpOnlyRefreshAndReadableXsrfCookies() throws Exception {
        String email = aVerifiedUser();

        MvcResult result = mvc.perform(login(email, PASSWORD))
                .andExpect(status().isOk())
                // access token present in body, refresh token absent from JSON
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.user.email").value(email))
                // refresh cookie: HttpOnly, scoped to /api/v1/auth, non-empty
                .andExpect(cookie().httpOnly(CookieService.REFRESH_COOKIE, true))
                .andExpect(cookie().path(CookieService.REFRESH_COOKIE, "/api/v1/auth"))
                // XSRF cookie: readable by JS (not HttpOnly), path /
                .andExpect(cookie().httpOnly(CookieService.CSRF_COOKIE, false))
                .andExpect(cookie().path(CookieService.CSRF_COOKIE, "/"))
                .andReturn();

        assertSameSiteStrict(result, CookieService.REFRESH_COOKIE);
        assertSameSiteStrict(result, CookieService.CSRF_COOKIE);
        assertNotNull(result.getResponse().getCookie(CookieService.REFRESH_COOKIE).getValue());
        assertFalse(result.getResponse().getCookie(CookieService.REFRESH_COOKIE).getValue().isBlank());
    }

    @Test
    void invalidCredentialsAre401AndSetNoCookies() throws Exception {
        String email = aVerifiedUser();
        mvc.perform(login(email, "wrong-password"))
                .andExpect(status().isUnauthorized())
                .andExpect(result -> assertNull(result.getResponse().getCookie(CookieService.REFRESH_COOKIE)));
    }

    @Test
    void disabledAccountCannotLogIn() throws Exception {
        String email = aUser(user -> { user.setEmailVerified(true); user.setEnabled(false); });
        mvc.perform(login(email, PASSWORD)).andExpect(status().isForbidden());
    }

    @Test
    void unverifiedEmailIsBlockedFromLogin() throws Exception {
        String email = aUser(user -> { user.setEmailVerified(false); user.setEnabled(true); });
        mvc.perform(login(email, PASSWORD)).andExpect(status().isForbidden());
    }

    @Test
    void refreshViaCookieRotatesTheCookieAndReturnsANewAccessToken() throws Exception {
        String email = aVerifiedUser();
        Cookie first = refreshCookieFrom(mvc.perform(login(email, PASSWORD)).andReturn());

        MvcResult refreshed = mvc.perform(post("/api/v1/auth/refresh").cookie(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn();

        Cookie rotated = refreshCookieFrom(refreshed);
        assertNotNull(rotated.getValue());
        assertNotEquals(first.getValue(), rotated.getValue(), "refresh token rotates on every refresh");
    }

    @Test
    void refreshWithoutTheCookieIs401() throws Exception {
        mvc.perform(post("/api/v1/auth/refresh")).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshTokenReuseIsDetectedAndRevokesTheWholeFamily() throws Exception {
        String email = aVerifiedUser();
        Cookie original = refreshCookieFrom(mvc.perform(login(email, PASSWORD)).andReturn());

        // First use rotates successfully.
        Cookie rotated = refreshCookieFrom(mvc.perform(post("/api/v1/auth/refresh").cookie(original))
                .andExpect(status().isOk()).andReturn());

        // Replaying the already-used original is reuse: 401 and the family is revoked.
        mvc.perform(post("/api/v1/auth/refresh").cookie(original)).andExpect(status().isUnauthorized());

        // The rotated token that came after it is now revoked too (reuse-detection family revocation).
        mvc.perform(post("/api/v1/auth/refresh").cookie(rotated)).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesTheRefreshTokenAndClearsTheCookie() throws Exception {
        String email = aVerifiedUser();
        Cookie refresh = refreshCookieFrom(mvc.perform(login(email, PASSWORD)).andReturn());

        MvcResult logout = mvc.perform(post("/api/v1/auth/logout").cookie(refresh))
                .andExpect(status().isNoContent())
                // cleared cookie: Max-Age 0
                .andExpect(cookie().maxAge(CookieService.REFRESH_COOKIE, 0))
                .andReturn();
        assertEquals("", logout.getResponse().getCookie(CookieService.REFRESH_COOKIE).getValue());

        // The revoked token can no longer refresh.
        mvc.perform(post("/api/v1/auth/refresh").cookie(refresh)).andExpect(status().isUnauthorized());
    }

    @Test
    void anExpiredRefreshTokenIs401() throws Exception {
        String email = aVerifiedUser();
        Cookie refresh = refreshCookieFrom(mvc.perform(login(email, PASSWORD)).andReturn());

        // Force the stored token to be expired (the raw value in the cookie is unchanged; only its row expires).
        int updated = jdbc.update(
                "UPDATE auth_tokens SET expires_at = TIMESTAMPADD(MINUTE, -1, NOW()) WHERE type = 'REFRESH' AND used_at IS NULL");
        assertTrue(updated >= 1, "the just-issued refresh token row should be present");

        mvc.perform(post("/api/v1/auth/refresh").cookie(refresh)).andExpect(status().isUnauthorized());
    }

    /** Ten requests with one stolen or copied cookie at the same moment must not become ten sessions. */
    @Test
    void manyRefreshesAtTheSameMomentGiveOneNewSession() throws Exception {
        String email = aVerifiedUser();
        Cookie original = refreshCookieFrom(mvc.perform(login(email, PASSWORD)).andReturn());

        List<Object> answers = Concurrently.together(Collections.nCopies(10, () ->
                mvc.perform(post("/api/v1/auth/refresh").cookie(original)).andReturn().getResponse().getStatus()));

        assertEquals(1, answers.stream().filter(status -> status.equals(200)).count(), () -> "answers: " + answers);
        assertEquals(9, answers.stream().filter(status -> status.equals(401)).count(), () -> "answers: " + answers);
        assertTrue(jdbc.queryForObject("SELECT COUNT(*) FROM auth_tokens t JOIN users u ON u.id = t.user_id"
                + " WHERE u.email = ? AND t.type = 'REFRESH' AND t.used_at IS NULL", Long.class, email) <= 1);
    }

    @Test
    void passwordGuessingStopsAndTheOwnerAtAnotherAddressCanStillLogIn() throws Exception {
        String email = aVerifiedUser();
        for (int i = 0; i < 10; i++) {
            mvc.perform(login(email, "wrong-" + i).header("X-Client-Ip", "203.0.113.7")).andExpect(status().isUnauthorized());
        }

        // Now even the right password is refused there, so a guess tells nothing.
        mvc.perform(login(email, PASSWORD).header("X-Client-Ip", "203.0.113.7"))
                .andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
        mvc.perform(login(email, PASSWORD).header("X-Client-Ip", "198.51.100.4")).andExpect(status().isOk());
    }

    @Test
    void manyGuessesAtTheSameMomentDoNotGetPastTheLimit() throws Exception {
        String email = aVerifiedUser();
        List<Object> answers = Concurrently.together(Collections.nCopies(20, () ->
                mvc.perform(login(email, "wrong").header("X-Client-Ip", "203.0.113.8")).andReturn().getResponse().getStatus()));

        assertEquals(10, answers.stream().filter(status -> status.equals(401)).count(), () -> "answers: " + answers);
        assertEquals(10, answers.stream().filter(status -> status.equals(429)).count(), () -> "answers: " + answers);
    }

    @Test
    void guessesFromManyAddressesStopToo() throws Exception {
        String email = aVerifiedUser();
        for (int i = 0; i < 50; i++) {
            mvc.perform(login(email, "wrong").header("X-Client-Ip", "203.0.113." + (100 + i / 5))).andExpect(status().isUnauthorized());
        }
        mvc.perform(login(email, "wrong").header("X-Client-Ip", "198.51.100.9")).andExpect(status().isTooManyRequests());
    }

    @Test
    void aRightPasswordClearsTheCount() throws Exception {
        String email = aVerifiedUser();
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i < 9; i++) {
                mvc.perform(login(email, "wrong")).andExpect(status().isUnauthorized());
            }
            mvc.perform(login(email, PASSWORD)).andExpect(status().isOk());
        }
    }

    // ------------------------------------------------------------------ helpers

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder login(String email, String password) {
        return post("/api/v1/auth/login").contentType(APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private Cookie refreshCookieFrom(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie(CookieService.REFRESH_COOKIE);
        assertNotNull(cookie, "login/refresh must set the refresh_token cookie");
        return cookie;
    }

    /** MockMvc exposes SameSite on the raw Set-Cookie header rather than on the Cookie object. */
    private void assertSameSiteStrict(MvcResult result, String name) {
        boolean strict = result.getResponse().getHeaders("Set-Cookie").stream()
                .anyMatch(h -> h.startsWith(name + "=") && h.contains("SameSite=Strict"));
        assertTrue(strict, name + " must be SameSite=Strict");
    }

    private String aVerifiedUser() {
        return aUser(user -> { user.setEmailVerified(true); user.setEnabled(true); });
    }

    private String aUser(java.util.function.Consumer<User> customize) {
        User user = new User();
        user.setFullName("Cookie Test");
        user.setEmail("cookie-" + UUID.randomUUID() + "@example.test");
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setRole(Role.USER);
        customize.accept(user);
        return users.saveAndFlush(user).getEmail();
    }
}
