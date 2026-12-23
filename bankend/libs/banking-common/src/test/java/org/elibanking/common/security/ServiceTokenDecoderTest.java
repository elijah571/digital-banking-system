package org.elibanking.common.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.elibanking.common.testsupport.TestServiceKeys;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A stolen key lets a thief act as one service only (SEC-1). */
class ServiceTokenDecoderTest {

    private final JwtDecoder account = ServiceTokenDecoder.create(TestServiceKeys.PUBLIC_KEYS, "account-service");

    @Test
    void aServiceIsAcceptedUnderItsOwnName() {
        String token = new ServiceTokens(TestServiceKeys.WALLET, "wallet-service", "account-service").token();
        assertThat(account.decode(token).getSubject()).isEqualTo("wallet-service");
    }

    @Test
    void noServiceCanSignInTheNameOfAnother() {
        String[] callers = {"transaction-service", "wallet-service", "payment-service", "fraud-detection-service", "notification-service"};
        for (String thief : callers) {
            for (String victim : callers) {
                if (!thief.equals(victim)) {
                    refused(new ServiceTokens(TestServiceKeys.of(thief), victim, "account-service").token());
                }
            }
        }
    }

    @Test
    void aServiceThatIsNotListedIsRefused() {
        String onlyWallet = java.util.Arrays.stream(TestServiceKeys.PUBLIC_KEYS.split(","))
                .filter(entry -> entry.startsWith("wallet-service=")).findFirst().orElseThrow();
        JwtDecoder payment = ServiceTokenDecoder.create(onlyWallet, "payment-service");
        String token = new ServiceTokens(TestServiceKeys.PAYMENT, "payment-service", "payment-service").token();
        assertThatThrownBy(() -> payment.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void anotherAudienceAndAnOldTokenAreRefused() {
        refused(new ServiceTokens(TestServiceKeys.WALLET, "wallet-service", "auth-service").token());
        Clock anHourAgo = Clock.fixed(Instant.now().minusSeconds(3600), ZoneOffset.UTC);
        refused(new ServiceTokens(TestServiceKeys.WALLET, "wallet-service", "account-service", anHourAgo).token());
    }

    /** The public key is known to many. It must not work as an HMAC secret, and a token with no signature is not a token. */
    @Test
    void anHmacTokenMadeFromThePublicKeyAndAnUnsignedTokenAreRefused() throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(ServiceTokens.ISSUER).subject("wallet-service")
                .audience("account-service").claim("role", "SERVICE").issueTime(new Date())
                .expirationTime(Date.from(Instant.now().plusSeconds(300))).build();
        SignedJWT hmac = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        hmac.sign(new MACSigner(ServiceKeys.publicKeys(TestServiceKeys.PUBLIC_KEYS).get("wallet-service").getEncoded()));
        refused(hmac.serialize());
        refused(new PlainJWT(claims).serialize());
    }

    private void refused(String token) {
        assertThatThrownBy(() -> account.decode(token)).isInstanceOf(JwtException.class);
    }
}
