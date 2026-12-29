package org.elibanking.notificationservice;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.elibanking.common.testsupport.TestServiceKeys;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/** A really signed login token, as auth-service makes it. */
public final class TestLogin {

    private TestLogin() {
    }

    public static String of(String userId, String email, String name, List<String> roles, Set<String> rights) throws Exception {
        KeyFactory keys = KeyFactory.getInstance("EC");
        ECKey key = new ECKey.Builder(Curve.P_256, (ECPublicKey) keys.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(TestServiceKeys.LOGIN_PUBLIC))))
                .privateKey((ECPrivateKey) keys.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(TestServiceKeys.LOGIN)))).build();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("elibanking-auth").subject(userId).claim("role", roles.isEmpty() ? "USER" : "ADMIN").claim("email", email).claim("name", name)
                .claim("roles", roles).claim("authorities", List.copyOf(rights))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build();
        return "Bearer " + new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)))
                .encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.ES256).build(), claims)).getTokenValue();
    }
}
