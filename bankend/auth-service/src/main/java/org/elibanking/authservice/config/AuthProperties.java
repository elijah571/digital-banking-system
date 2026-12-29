package org.elibanking.authservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * @param privateKey              signs the access tokens (ES256); no other service has it
 * @param jwtIssuer               "iss" claim; the gateway only accepts tokens with this issuer
 * @param accessTokenTtl          lifetime of the JWT access token
 * @param refreshTokenTtl         lifetime of a refresh token
 * @param verificationCodeTtl     lifetime of the 6-digit code that confirms an email
 * @param passwordResetTokenTtl   lifetime of the password-reset token
 * @param passwordResetUrl        page that lets the user choose a new password (token is appended as ?token=)
 * @param adminEmail              admin account created on first start (optional)
 * @param adminPassword           its initial password
 * @param secondAdminEmail        second super admin, a different person: staff access and money adjustments need two (optional)
 * @param secondAdminPassword     its initial password
 * @param accessRequestTtl        how long a staff access request waits for the second admin
 * @param cookieSecure            whether auth cookies carry the {@code Secure} attribute (true in prod/https, false for local http dev)
 * @param signUpDomains           when it is not empty, only emails of these domains can sign up (a demo that cannot send emails)
 * @param sharedLoginsDomain      the public demo only: nobody can reset the passwords of this email domain, because its inbox is public
 */
@ConfigurationProperties(prefix = "auth")
public record AuthProperties(
        String privateKey,
        String jwtIssuer,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        Duration verificationCodeTtl,
        Duration passwordResetTokenTtl,
        String passwordResetUrl,
        String adminEmail,
        String adminPassword,
        String secondAdminEmail,
        String secondAdminPassword,
        Duration accessRequestTtl,
        boolean cookieSecure,
        List<String> signUpDomains,
        String sharedLoginsDomain
) {
}
