package org.elibanking.common.security;

import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.elibanking.common.testsupport.TestServiceKeys;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServiceTokensTest {

    private static final Instant START = Instant.parse("2026-11-04T10:00:00Z");

    @Test
    void theTokenNamesTheCallerAndTheCalleeAndLastsFiveMinutes() throws Exception {
        ServiceTokens tokens = new ServiceTokens(TestServiceKeys.TRANSACTION, "transaction-service", "account-service", new Ticking(START));

        SignedJWT jwt = SignedJWT.parse(tokens.token());
        assertTrue(jwt.verify(new ECDSAVerifier(ServiceKeys.publicKeys(TestServiceKeys.PUBLIC_KEYS).get("transaction-service"))), "signed with its own key");
        JWTClaimsSet claims = jwt.getJWTClaimsSet();
        assertEquals(ServiceTokens.ISSUER, claims.getIssuer());
        assertEquals("transaction-service", claims.getSubject(), "the subject is the calling service");
        assertEquals(List.of("account-service"), claims.getAudience(), "the audience is the service being called");
        assertEquals("SERVICE", claims.getStringClaim("role"));
        assertEquals(Duration.ofMinutes(5).getSeconds(), Duration.between(
                claims.getIssueTime().toInstant(), claims.getExpirationTime().toInstant()).getSeconds());
    }

    @Test
    void theSameTokenIsReusedUntilItIsNearlyExpiredThenRenewed() {
        Ticking clock = new Ticking(START);
        ServiceTokens tokens = new ServiceTokens(TestServiceKeys.PAYMENT, "payment-service", "account-service", clock);

        String first = tokens.token();
        clock.at(START.plus(Duration.ofMinutes(1)));
        assertEquals(first, tokens.token(), "a token a minute old is reused");

        clock.at(START.plus(Duration.ofMinutes(4)));
        assertNotEquals(first, tokens.token(), "a token four minutes old is replaced before it expires");
    }

    @Test
    void aTokenIsNotMintedWithoutAUsableKeyNameOrAudience() {
        assertThrows(IllegalArgumentException.class,
                () -> new ServiceTokens("not-a-key", "transaction-service", "account-service"), "not a key");
        assertThrows(IllegalArgumentException.class,
                () -> new ServiceTokens(null, "transaction-service", "account-service"), "no key");
        assertThrows(IllegalArgumentException.class,
                () -> new ServiceTokens(TestServiceKeys.TRANSACTION, " ", "account-service"), "blank subject");
        assertThrows(IllegalArgumentException.class,
                () -> new ServiceTokens(TestServiceKeys.TRANSACTION, "x".repeat(101), "account-service"), "subject over 100 characters");
        assertThrows(IllegalArgumentException.class,
                () -> new ServiceTokens(TestServiceKeys.TRANSACTION, "transaction-service", ""), "blank audience");
    }

    /** A clock the test can move forward without sleeping. */
    private static final class Ticking extends Clock {

        private Instant now;

        Ticking(Instant now) {
            this.now = now;
        }

        void at(Instant instant) {
            this.now = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
