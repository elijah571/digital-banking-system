package org.elibanking.accountservice.security;

import org.elibanking.common.security.AdminJwtAuthenticationConverter;
import org.elibanking.common.security.ServiceTokenDecoder;
import org.elibanking.common.security.ServiceTokens;
import org.elibanking.common.security.UserTokenDecoder;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.core.authority.mapping.GrantedAuthoritiesMapper;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtIssuerAuthenticationManagerResolver;

import java.util.Map;

/**
 * Two kinds of bearer token, told apart by the issuer (wallet-plan 3.7):
 * <ul>
 *   <li>user tokens from auth-service: ES256 with the private key of auth-service, {@code iss=elibanking-auth}, role from the {@code role} claim;</li>
 *   <li>service tokens: ES256 with the private key of the calling service, {@code iss=elibanking-internal}, {@code role=SERVICE}, and
 *       {@code aud} containing this service.</li>
 * </ul>
 * A token of one kind never validates as the other, because the keys differ and the issuer and role are checked.
 */
@Configuration
class TokenConfig {

    @Bean
    AuthenticationManagerResolver<HttpServletRequest> bearerTokens(
            @Value("${auth.public-key:}") String loginPublicKey,
            @Value("${auth.jwt-issuer}") String userIssuer,
            @Value("${internal-auth.public-keys:}") String servicePublicKeys,
            @Value("${internal-auth.audience}") String audience) {
        var authorities = new AdminJwtAuthenticationConverter();

        JwtAuthenticationProvider user = new JwtAuthenticationProvider(
                UserTokenDecoder.create(loginPublicKey, userIssuer));
        user.setJwtAuthenticationConverter(authorities);

        JwtAuthenticationProvider service = new JwtAuthenticationProvider(
                ServiceTokenDecoder.create(servicePublicKeys, audience));
        service.setJwtAuthenticationConverter(authorities);

        Map<String, AuthenticationManager> managers = Map.of(
                userIssuer, new ProviderManager(user),
                ServiceTokens.ISSUER, new ProviderManager(service));
        AuthenticationManagerResolver<String> byIssuer = issuer -> {
            AuthenticationManager manager = managers.get(issuer);
            if (manager == null) {
                throw new InvalidBearerTokenException("unknown token issuer");
            }
            return manager;
        };
        return new JwtIssuerAuthenticationManagerResolver(byIssuer);
    }
}
