package org.elibanking.authservice.service;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.elibanking.authservice.config.AuthProperties;
import org.elibanking.authservice.entity.User;
import org.elibanking.common.security.AdminRbac;
import org.elibanking.common.security.ServiceKeys;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/** Issues access tokens, signed with ES256. The other services check them with the public key ({@code UserTokenDecoder}). */
@Service
public class JwtService {

    private final ECDSASigner signer;
    private final AuthProperties props;

    public JwtService(AuthProperties props) {
        this.props = props;
        try {
            this.signer = new ECDSASigner(ServiceKeys.privateKey("LOGIN_PRIVATE_KEY", props.privateKey()));
        } catch (JOSEException e) {
            throw new IllegalStateException("LOGIN_PRIVATE_KEY is not usable for ES256", e);
        }
    }

    public String issueAccessToken(User user) {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(props.jwtIssuer())
                .subject(user.getId())
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(props.accessTokenTtl())))
                .claim("email", user.getEmail())
                .claim("name", user.getFullName())
                // Keep the legacy role claim for service ownership checks while issuing a least-privilege staff role and authorities.
                .claim("role", user.getRole().isStaff() ? "ADMIN" : "USER")
                .claim("roles", user.getRole().isStaff() ? java.util.List.of(user.getRole().staffRoleClaim()) : java.util.List.of())
                .claim("authorities", AdminRbac.permissionsFor(user.getRole().name()).stream().sorted().toList())
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), claims);
        try {
            jwt.sign(signer);
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not sign JWT", e);
        }
        return jwt.serialize();
    }

    public long accessTokenTtlSeconds() {
        return props.accessTokenTtl().toSeconds();
    }
}
