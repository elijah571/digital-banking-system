package org.elibanking.apigateway.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.web.server.ServerWebExchange;
import org.elibanking.common.security.AdminJwtAuthenticationConverter;
import org.elibanking.common.security.AdminRbac;
import org.elibanking.common.security.UserTokenDecoder;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

/**
 * All authentication and role checks happen here, in one place.
 * <ul>
 *   <li>public: auth flows (register, login, verify, reset…), Stripe, Monnify and Flutterwave webhooks, health, Swagger</li>
 *   <li>ADMIN: user management, block / deduct / credit, list all accounts / transactions, /api/v1/admin/** (account-service admin endpoints), actuator</li>
 *   <li>everything else under /api: any logged-in user (ownership is checked by each service)</li>
 * </ul>
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    private static final String[] PUBLIC_AUTH = {
            "/api/v1/auth/register", "/api/v1/auth/verify-email", "/api/v1/auth/resend-verification",
            "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout",
            "/api/v1/auth/forgot-password", "/api/v1/auth/reset-password"
    };
    private static final String[] PUBLIC_DOCS = {
            "/swagger-ui.html", "/swagger-ui/**", "/webjars/**", "/v3/api-docs/**", "/docs/**"
    };

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)          // stateless JWT API, no cookies
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .authorizeExchange(ex -> ex
                        .pathMatchers(HttpMethod.OPTIONS).permitAll()
                        .pathMatchers(PUBLIC_AUTH).permitAll()
                        .pathMatchers(HttpMethod.POST, "/api/v1/payments/webhook").permitAll()
                        // An old way to pay in dollars. No page uses it, and it never credits an account, so a payment there would be lost.
                        .pathMatchers("/api/v1/payments/create-order").denyAll()
                        .pathMatchers(HttpMethod.POST, "/api/v1/webhooks/monnify").permitAll()
                        .pathMatchers(HttpMethod.POST, "/webhooks/flutterwave").permitAll()
                        .pathMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .pathMatchers(PUBLIC_DOCS).permitAll()
                        .pathMatchers(HttpMethod.GET, "/api/v1/users", "/api/v1/users/**").hasAnyAuthority(AdminRbac.CUSTOMERS_READ, AdminRbac.ADMIN_USERS_READ)
                        .pathMatchers(HttpMethod.POST, "/api/v1/users/staff", "/api/v1/users/access-requests/*/approve", "/api/v1/users/access-requests/*/reject").hasAuthority(AdminRbac.ADMIN_USERS_MANAGE)
                        .pathMatchers(HttpMethod.PATCH, "/api/v1/users/**").hasAnyAuthority(AdminRbac.CUSTOMERS_MANAGE, AdminRbac.ADMIN_USERS_MANAGE)
                        .pathMatchers(HttpMethod.GET, "/api/v1/accounts").hasAuthority(AdminRbac.ACCOUNTS_READ)
                        .pathMatchers(HttpMethod.PUT, "/api/v1/accounts/*/block").hasAuthority(AdminRbac.ACCOUNTS_FREEZE)
                        .pathMatchers("/api/v1/accounts/unblock-requests", "/api/v1/accounts/unblock-requests/**").hasAuthority(AdminRbac.ACCOUNTS_FREEZE)
                        .pathMatchers(HttpMethod.GET, "/api/v1/transactions").hasAuthority(AdminRbac.TRANSACTIONS_READ)
                        .pathMatchers(HttpMethod.GET, "/api/v1/transactions/risk-alerts").hasAuthority(AdminRbac.RISK_ALERTS_READ)
                        .pathMatchers(HttpMethod.POST, "/api/v1/transactions/*/risk-review").hasAuthority(AdminRbac.RISK_ALERTS_RESOLVE)
                        .pathMatchers(HttpMethod.GET, "/api/v1/accounts/verification/admin/reviews/*/papers").hasAuthority(AdminRbac.KYC_REVIEW)
                        .pathMatchers(HttpMethod.GET, "/api/v1/accounts/verification/admin/reviews").hasAuthority(AdminRbac.KYC_READ)
                        .pathMatchers(HttpMethod.POST, "/api/v1/accounts/verification/admin/reviews/**").hasAuthority(AdminRbac.KYC_REVIEW)
                        .pathMatchers(HttpMethod.GET, "/api/v1/admin/audit").hasAuthority(AdminRbac.AUDIT_LOGS_READ)
                        .pathMatchers(HttpMethod.GET, "/api/v1/admin/payouts").hasAuthority(AdminRbac.PAYOUTS_READ)
                        .pathMatchers(HttpMethod.POST, "/api/v1/admin/payouts/*/reroute", "/api/v1/admin/payouts/*/cancel-and-refund").hasAuthority(AdminRbac.PAYOUTS_APPROVE)
                        .pathMatchers(HttpMethod.GET, "/api/v1/admin/ledger/reconciliation").hasAuthority(AdminRbac.RECONCILIATION_READ)
                        .pathMatchers(HttpMethod.POST, "/api/v1/wallet/withdrawals/*/approve", "/api/v1/wallet/withdrawals/*/reject").hasAuthority(AdminRbac.PAYOUTS_APPROVE)
                        .pathMatchers(HttpMethod.GET, "/api/v1/support/admin/**").hasAuthority(AdminRbac.SUPPORT_READ)
                        .pathMatchers("/api/v1/support/admin/**").hasAuthority(AdminRbac.SUPPORT_REPLY)
                        .pathMatchers("/actuator/**").hasAuthority("ROLE_SUPER_ADMIN")
                        .pathMatchers("/api/v1/admin/**").hasAuthority("ROLE_SUPER_ADMIN")
                        .pathMatchers("/api/**").authenticated()
                        .anyExchange().denyAll())
                .oauth2ResourceServer(rs -> rs
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint((exchange, e) ->
                                problem(exchange, HttpStatus.UNAUTHORIZED, "Missing, invalid or expired access token. Log in via POST /api/v1/auth/login"))
                        .accessDeniedHandler((exchange, e) ->
                                problem(exchange, HttpStatus.FORBIDDEN, "You do not have permission to do this")))
                .exceptionHandling(eh -> eh
                        .authenticationEntryPoint((exchange, e) ->
                                problem(exchange, HttpStatus.UNAUTHORIZED, "Missing, invalid or expired access token. Log in via POST /api/v1/auth/login"))
                        .accessDeniedHandler((exchange, e) ->
                                problem(exchange, HttpStatus.FORBIDDEN, "You do not have permission to do this")))
                .build();
    }

    /** Tokens signed by auth-service, checked with its public key; issuer, subject and expiry are validated. */
    @Bean
    public ReactiveJwtDecoder jwtDecoder(@Value("${auth.public-key:}") String publicKey,
                                         @Value("${auth.jwt-issuer}") String issuer) {
        JwtDecoder decoder = UserTokenDecoder.create(publicKey, issuer);
        // The check only calculates. It never waits for a network or a disk, so it may run on the event loop.
        return token -> Mono.fromCallable(() -> decoder.decode(token));
    }

    /** Read signed role and granular authority claims minted by auth-service. */
    private ReactiveJwtAuthenticationConverterAdapter jwtAuthenticationConverter() {
        return new ReactiveJwtAuthenticationConverterAdapter(new AdminJwtAuthenticationConverter());
    }

    private static Mono<Void> problem(ServerWebExchange exchange, HttpStatus status, String detail) {
        var response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.empty();
        }
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        String body = "{\"type\":\"about:blank\",\"title\":\"" + status.getReasonPhrase() + "\",\"status\":" + status.value()
                + ",\"detail\":\"" + detail + "\",\"instance\":\"" + exchange.getRequest().getPath().value() + "\"}";
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }
}
