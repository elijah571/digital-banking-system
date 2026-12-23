package org.elibanking.walletservice;

import org.elibanking.common.security.ServiceKeys;
import org.elibanking.common.testsupport.TestServiceKeys;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

/** Mints tokens the way auth-service and the calling services do, for tests only. */
public final class TestTokens {

    /** Test values. Both are at least 32 bytes, as the application requires. WRONG_SECRET is one that no service knows. */
    public static final String USER_SECRET = "user-secret-for-tests-0123456789abcdef";
    public static final String WRONG_SECRET = "wrong-secret-for-tests-0123456789abcdef";

    public static final String USER_ISSUER = "elibanking-auth";
    public static final String SERVICE_ISSUER = "elibanking-internal";
    public static final String AUDIENCE = "wallet-service";

    private TestTokens() {
    }

    public static String userToken(String userId, String role) {
        return userToken(userId, role, "Bob Example");
    }

    public static String userToken(String userId, String role, String fullName) {
        return sign(USER_SECRET, USER_ISSUER, null, userId, role, fullName, Duration.ofMinutes(10));
    }

    public static String auditorToken(String userId) {
        Instant now = Instant.now();
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(USER_ISSUER).subject(userId)
                    .issueTime(Date.from(now.minus(Duration.ofMinutes(1))))
                    .expirationTime(Date.from(now.plus(Duration.ofMinutes(10))))
                    .claim("role", "ADMIN").claim("name", "Auditor")
                    .claim("roles", List.of("ROLE_AUDITOR"))
                    .claim("authorities", List.of("customers.read", "accounts.read", "kyc.read", "ledger.read",
                            "reconciliation.read", "transactions.read", "payouts.read", "risk.alerts.read",
                            "audit.logs.read"))
                    .claim("email", userId + "@example.test").build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(USER_SECRET.getBytes(StandardCharsets.UTF_8)));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("could not sign an auditor token", e);
        }
    }

    public static String expiredUserToken(String userId) {
        return sign(USER_SECRET, USER_ISSUER, null, userId, "USER", "Bob Example", Duration.ofMinutes(-5));
    }

    /** A service token for wallet-service, the way a calling service would mint it. */
    public static String serviceToken() {
        return serviceTokenFor(AUDIENCE);
    }

    public static String serviceTokenFor(String audience) {
        return signAsService(audience, "transaction-service");
    }

    /** A valid service token whose subject is the named service (for the allow-list tests). */
    public static String serviceTokenAs(String subject) {
        return signAsService(AUDIENCE, subject);
    }

    /** A valid service token with no subject: it has no actor, so wallet-service must refuse it. */
    public static String serviceTokenWithoutSubject() {
        return signAsService(AUDIENCE, null);
    }

    /** A user-issuer token signed with a wrong secret: the signature does not match the user decoder. */
    public static String userTokenWithTheWrongSecret(String userId) {
        return sign(WRONG_SECRET, USER_ISSUER, null, userId, "ADMIN", "Bob Example", Duration.ofMinutes(10));
    }

    /** Signs with the private key of the service in {@code subject}, the way that service does. */
    private static String signAsService(String audience, String subject) {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(SERVICE_ISSUER).subject(subject).audience(audience)
                .issueTime(Date.from(now.minus(Duration.ofMinutes(1))))
                .expirationTime(Date.from(now.plus(Duration.ofMinutes(5))))
                .claim("role", "SERVICE").build();
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), claims);
            jwt.sign(new ECDSASigner(ServiceKeys.privateKey(TestServiceKeys.of(subject))));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("could not sign a test service token", e);
        }
    }

    private static String sign(String secret, String issuer, String audience, String subject, String role,
                               String fullName, Duration lifetime) {
        Instant now = Instant.now();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject(subject)
                .issueTime(Date.from(now.minus(Duration.ofMinutes(1))))
                .expirationTime(Date.from(now.plus(lifetime)))
                .claim("role", role)
                .claim("email", subject + "@example.test");
        if (fullName != null) {
            claims.claim("name", fullName);
        }
        if (audience != null) {
            claims.audience(audience);
        }
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
            jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("could not sign a test token", e);
        }
    }
}
