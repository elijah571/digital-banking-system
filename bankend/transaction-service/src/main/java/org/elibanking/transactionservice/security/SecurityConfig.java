package org.elibanking.transactionservice.security;

import org.elibanking.common.security.AdminJwtAuthenticationConverter;
import org.elibanking.common.security.AdminRbac;
import org.elibanking.common.security.AuditorReadOnlyFilter;
import org.elibanking.common.security.ServiceTokenDecoder;
import org.elibanking.common.security.UserTokenDecoder;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;


/**
 * Every /api route needs a user token from auth-service (wallet-plan 3.7, D8). This service checks the token itself: the
 * gateway's X-User-* headers are not trusted.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    @Order(1)
    SecurityFilterChain internalSecurity(HttpSecurity http, @org.springframework.beans.factory.annotation.Qualifier("internalTokenDecoder") JwtDecoder internalTokens) throws Exception {
        http
                .securityMatcher("/internal/**")
                .csrf(csrf -> csrf.disable())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/internal/v1/audit")
                        .access((authentication, context) -> new AuthorizationDecision(
                                authentication.get() instanceof JwtAuthenticationToken jwt
                                        && "SERVICE".equals(jwt.getToken().getClaimAsString("role"))
                                        && "wallet-service".equals(jwt.getToken().getSubject())))
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.decoder(internalTokens)));
        return http.build();
    }

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, JwtDecoder userTokens) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/transactions").hasAuthority(AdminRbac.TRANSACTIONS_READ)
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/transactions/risk-alerts").hasAuthority(AdminRbac.RISK_ALERTS_READ)
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/transactions/*/risk-review").hasAuthority(AdminRbac.RISK_ALERTS_RESOLVE)
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.decoder(userTokens)
                        .jwtAuthenticationConverter(new AdminJwtAuthenticationConverter())));
        http.addFilterAfter(new AuditorReadOnlyFilter(), org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    /** Login tokens from auth-service: the issuer is checked, and so is the subject, which is the user id. */
    @Bean
    JwtDecoder userTokens(@Value("${auth.public-key:}") String publicKey, @Value("${auth.jwt-issuer}") String issuer) {
        return UserTokenDecoder.create(publicKey, issuer);
    }

    @Bean("internalTokenDecoder")
    JwtDecoder internalTokenDecoder(@Value("${internal-auth.public-keys:}") String publicKeys,
                                    @Value("${internal-auth.inbound-audience}") String audience) {
        return ServiceTokenDecoder.create(publicKeys, audience);
    }
}
