package org.elibanking.authservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * @param privateKey              signs the access tokens (ES256); no other service has it
 * @param jwtIssuer               "iss" claim; the gateway only accepts tokens with this issuer
 * @param accessTokenTtl          lifetime of the JWT access token
 * @param refreshTokenTtl         lifetime of a refresh token
 * @param verificationTokenTtl    lifetime of the email-verification link
 * @param passwordResetTokenTtl   lifetime of the password-reset token
 * @param publicBaseUrl           public URL of the gateway, used to build the link in the verification email
 * @param passwordResetUrl        page that lets the user choose a new password (token is appended as ?token=)
 * @param adminEmail              admin account created on first start (optional)
 * @param adminPassword           its initial password
 * @param secondAdminEmail        second super admin, a different person: staff access and money adjustments need two (optional)
 * @param secondAdminPassword     its initial password
 * @param accessRequestTtl        how long a staff access request waits for the second admin
 * @param cookieSecure            whether auth cookies carry the {@code Secure} attribute (true in prod/https, false for local http dev)
 * @param signUpDomains           when it is not empty, only emails of these domains can sign up (the public demo: nobody gives a real email)
 */
@ConfigurationProperties(prefix = "auth")
public record AuthProperties(
        String privateKey,
        String jwtIssuer,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        Duration verificationTokenTtl,
        Duration passwordResetTokenTtl,
        String publicBaseUrl,
        String passwordResetUrl,
        String adminEmail,
        String adminPassword,
        String secondAdminEmail,
        String secondAdminPassword,
        Duration accessRequestTtl,
        boolean cookieSecure,
        List<String> signUpDomains
) {
}
