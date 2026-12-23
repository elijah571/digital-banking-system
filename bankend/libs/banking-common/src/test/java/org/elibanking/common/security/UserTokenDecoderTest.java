package org.elibanking.common.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.elibanking.common.testsupport.TestServiceKeys;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Only auth-service can make a login. What another service holds is not enough to make one (SEC-2). */
class UserTokenDecoderTest {

    private static final String ISSUER = "elibanking-auth";

    private final JwtDecoder decoder = UserTokenDecoder.create(TestServiceKeys.LOGIN_PUBLIC, ISSUER);

    @Test
    void aLoginSignedByAuthServiceIsAccepted() throws Exception {
        assertThat(decoder.decode(signed(TestServiceKeys.LOGIN, admin("staff-1", ISSUER, 600))).getSubject()).isEqualTo("staff-1");
    }

    @Test
    void noOtherServiceCanMakeALogin() throws Exception {
        for (String service : new String[]{"transaction-service", "wallet-service", "payment-service", "fraud-detection-service",
                "notification-service"}) {
            refused(signed(TestServiceKeys.of(service), admin("staff-1", ISSUER, 600)));
        }
    }

    /** Every service has the public key, so it must not work as an HMAC secret, in any form. */
    @Test
    void anHmacTokenMadeFromThePublicKeyAndAnUnsignedTokenAreRefused() throws Exception {
        JWTClaimsSet claims = admin("staff-1", ISSUER, 600);
        for (byte[] secret : new byte[][]{ServiceKeys.publicKey("key", TestServiceKeys.LOGIN_PUBLIC).getEncoded(),
                TestServiceKeys.LOGIN_PUBLIC.getBytes(StandardCharsets.UTF_8)}) {
            SignedJWT hmac = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            hmac.sign(new MACSigner(secret));
            refused(hmac.serialize());
        }
        refused(new PlainJWT(claims).serialize());
    }

    @Test
    void aChangedTokenIsRefused() throws Exception {
        String[] user = signed(TestServiceKeys.LOGIN, admin("user-1", ISSUER, 600)).split("\\.");
        String[] staff = signed(TestServiceKeys.LOGIN, admin("staff-1", ISSUER, 600)).split("\\.");
        refused(user[0] + "." + staff[1] + "." + user[2]);
    }

    @Test
    void anotherIssuerAnOldTokenAndAMissingSubjectAreRefused() throws Exception {
        refused(signed(TestServiceKeys.LOGIN, admin("staff-1", ServiceTokens.ISSUER, 600)));
        refused(signed(TestServiceKeys.LOGIN, admin("staff-1", ISSUER, -3600)));
        refused(signed(TestServiceKeys.LOGIN, admin(null, ISSUER, 600)));
        refused(signed(TestServiceKeys.LOGIN, admin(" ", ISSUER, 600)));
    }

    private static JWTClaimsSet admin(String subject, String issuer, long seconds) {
        return new JWTClaimsSet.Builder().issuer(issuer).subject(subject).claim("role", "ADMIN")
                .expirationTime(Date.from(Instant.now().plusSeconds(seconds))).build();
    }

    private static String signed(String privateKey, JWTClaimsSet claims) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), claims);
        jwt.sign(new ECDSASigner(ServiceKeys.privateKey("test key", privateKey)));
        return jwt.serialize();
    }

    private void refused(String token) {
        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }
}
