package org.elibanking.accountservice.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CallerArgumentResolverTest {

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    /** The papers of real people open only for a super admin, so the caller must keep the role of the token. */
    @Test
    void theRoleOfTheTokenReachesTheCaller() {
        assertTrue(caller("ADMIN", List.of("ROLE_SUPER_ADMIN"), List.of("kyc.read")).hasPermission("ROLE_SUPER_ADMIN"));
        Caller officer = caller("ADMIN", List.of("ROLE_COMPLIANCE_OFFICER"), List.of("kyc.read"));
        assertFalse(officer.hasPermission("ROLE_SUPER_ADMIN"));
        assertTrue(officer.hasPermission("kyc.read"));
        assertFalse(officer.hasPermission("payouts.approve"));
        assertFalse(caller("USER", List.of(), List.of()).hasPermission("kyc.read"));
    }

    private static Caller caller(String role, List<String> roles, List<String> authorities) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "ES256").subject("user-1").claim("role", role).claim("roles", roles).claim("authorities", authorities).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        return (Caller) new CallerArgumentResolver().resolveArgument(null, null, null, null);
    }
}
