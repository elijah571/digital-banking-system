package org.elibanking.notificationservice.security;

import org.elibanking.common.security.AdminJwtAuthenticationConverter;
import org.elibanking.common.security.AdminRbac;
import org.elibanking.common.security.AuditorReadOnlyFilter;
import org.elibanking.common.security.UserTokenDecoder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/** Notices need the login token of a person. The demo inbox has no login: it exists only in the demo and in tests ({@code DemoInbox}). */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    JwtDecoder userTokens(@Value("${auth.public-key:}") String publicKey, @Value("${auth.jwt-issuer}") String issuer) {
        return UserTokenDecoder.create(publicKey, issuer);
    }

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())   // a bearer token, no cookies; the gateway checks the CSRF token of the website
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info", "/demo/inbox", "/error").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/support/admin/**").hasAuthority(AdminRbac.SUPPORT_READ)
                        .requestMatchers("/api/v1/support/admin/**").hasAuthority(AdminRbac.SUPPORT_REPLY)
                        .requestMatchers("/api/v1/support/**").authenticated()
                        .requestMatchers("/api/v1/notifications", "/api/v1/notifications/**").authenticated()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(new AdminJwtAuthenticationConverter())));
        http.addFilterAfter(new AuditorReadOnlyFilter(), BearerTokenAuthenticationFilter.class);
        return http.build();
    }
}
