package org.elibanking.common.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.security.interfaces.ECPublicKey;
import java.util.List;
import java.util.Map;

/**
 * Checks the service tokens that the internal API accepts (wallet-plan 3.7). The signature is checked with the public key of the service
 * that the token names in {@code sub}. So a token that names wallet-service is accepted only if wallet-service signed it. The token must
 * also carry the internal issuer, name this service in {@code aud}, and have {@code role=SERVICE}.
 */
public final class ServiceTokenDecoder {

    private ServiceTokenDecoder() {
    }

    public static JwtDecoder create(String publicKeys, String audience) {
        Map<String, ECPublicKey> callers = ServiceKeys.publicKeys(publicKeys);
        if (audience == null || audience.isBlank()) {
            throw new IllegalArgumentException("the audience (this service) must be set");
        }

        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        // No key for an unknown caller, or for another algorithm, means the token is refused.
        processor.setJWTClaimsSetAwareJWSKeySelector((header, claims, context) -> {
            ECPublicKey key = claims.getSubject() == null ? null : callers.get(claims.getSubject());
            return key == null || !JWSAlgorithm.ES256.equals(header.getAlgorithm()) ? List.of() : List.of(key);
        });
        processor.setJWTClaimsSetVerifier((claims, context) -> {
            // Spring Security checks the claims, below.
        });

        NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ServiceTokens.ISSUER),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD, aud -> aud != null && aud.contains(audience)),
                new JwtClaimValidator<String>("role", ServiceTokens.ROLE::equals)));
        return decoder;
    }
}
