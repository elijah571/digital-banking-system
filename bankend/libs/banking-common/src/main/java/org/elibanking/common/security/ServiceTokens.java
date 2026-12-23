package org.elibanking.common.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

/**
 * Mints the short-lived service token that a calling service sends to another service's internal API (wallet-plan 3.7).
 * The token is ES256, signed with the private key of the calling service, with {@code iss=elibanking-internal}, {@code role=SERVICE},
 * {@code sub} = the calling service's name, and {@code aud} = the service being called. It lasts 5 minutes. The same
 * token is reused until a minute before it expires, and then a new one is minted.
 *
 * <p>The callee checks it with the public key of the service in {@code sub} ({@link ServiceTokenDecoder}), so no service can sign as another.
 */
public final class ServiceTokens {

    public static final String ISSUER = "elibanking-internal";
    public static final String ROLE = "SERVICE";

    static final Duration LIFETIME = Duration.ofMinutes(5);
    static final Duration RENEW_BEFORE_EXPIRY = Duration.ofMinutes(1);

    private static final int SUBJECT_MAX_LENGTH = 100;

    private final ECDSASigner signer;
    private final String subject;
    private final String audience;
    private final Clock clock;
    private Issued current;

    private record Issued(String token, Instant renewAt) {
    }

    public ServiceTokens(String privateKey, String subject, String audience) {
        this(privateKey, subject, audience, Clock.systemUTC());
    }

    ServiceTokens(String privateKey, String subject, String audience, Clock clock) {
        if (subject == null || subject.isBlank() || subject.length() > SUBJECT_MAX_LENGTH) {
            throw new IllegalArgumentException("the service name (subject) must be 1 to " + SUBJECT_MAX_LENGTH
                    + " characters");
        }
        if (audience == null || audience.isBlank()) {
            throw new IllegalArgumentException("the audience (the service being called) must be set");
        }
        try {
            this.signer = new ECDSASigner(ServiceKeys.privateKey(privateKey));
        } catch (JOSEException e) {
            throw new IllegalArgumentException("the service private key is not usable for ES256", e);
        }
        this.subject = subject;
        this.audience = audience;
        this.clock = clock;
    }

    /** A token ready for an {@code Authorization: Bearer} header, without the prefix. */
    public synchronized String token() {
        Instant now = clock.instant();
        if (current == null || !now.isBefore(current.renewAt())) {
            current = mint(now);
        }
        return current.token();
    }

    private Issued mint(Instant now) {
        Instant expires = now.plus(LIFETIME);
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .subject(subject)
                .audience(audience)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expires))
                .claim("role", ROLE)
                .build();
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), claims);
            jwt.sign(signer);
            return new Issued(jwt.serialize(), expires.minus(RENEW_BEFORE_EXPIRY));
        } catch (JOSEException e) {
            throw new IllegalStateException("could not sign a service token", e);
        }
    }
}
