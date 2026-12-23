package org.elibanking.common.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.proc.SingleKeyJWSKeySelector;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Checks the login tokens of customers and staff. Only auth-service has the private key, so only it can make one. Every other service
 * has the public key, which can check a token and cannot make one. So a break-in at another service gives no way to make an admin login.
 */
public final class UserTokenDecoder {

    private UserTokenDecoder() {
    }

    public static JwtDecoder create(String publicKey, String issuer) {
        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        // ES256 with this key, and nothing else: not HS256 with the public key as its secret, and not a token without a signature.
        processor.setJWSKeySelector(new SingleKeyJWSKeySelector<>(JWSAlgorithm.ES256, ServiceKeys.publicKey("LOGIN_PUBLIC_KEY", publicKey)));
        processor.setJWTClaimsSetVerifier((claims, context) -> {
            // Spring Security checks the claims, below.
        });
        NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
        // A token with no subject could be read as an internal call, and internal calls skip ownership checks. Refuse it.
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<Jwt>(
                JwtValidators.createDefaultWithIssuer(issuer),
                new JwtClaimValidator<String>(JwtClaimNames.SUB, sub -> sub != null && !sub.isBlank())));
        return decoder;
    }
}
