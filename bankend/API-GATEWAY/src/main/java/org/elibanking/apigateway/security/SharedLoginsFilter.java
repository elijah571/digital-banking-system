package org.elibanking.apigateway.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * The public demo has logins that everybody shares ({@code SHARED_LOGINS_DOMAIN}). A visitor must not change their password or PIN,
 * or the next visitor is locked out. Visitors who signed up themselves can. The demo's public web server marks every call from the
 * internet with {@link #FROM_INTERNET}; the demo-keeper calls the gateway inside of the network, and still sets these PINs.
 */
@Component
@ConditionalOnExpression("!'${demo.shared-logins-domain:}'.isBlank()")
public class SharedLoginsFilter implements GlobalFilter, Ordered {

    public static final String FROM_INTERNET = "X-From-Internet";
    private static final String BODY = "{\"title\":\"Forbidden\",\"status\":403,\"detail\":"
            + "\"This login is shared by everybody, so its password and PIN cannot be changed. Create your own demo account to try this.\"}";

    private final String sharedDomain;

    public SharedLoginsFilter(@Value("${demo.shared-logins-domain}") String domain) {
        this.sharedDomain = "@" + domain.trim().toLowerCase(Locale.ROOT);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!changesALogin(exchange.getRequest()) || !exchange.getRequest().getHeaders().containsHeader(FROM_INTERNET)) {
            return chain.filter(exchange);
        }
        return exchange.getPrincipal()
                .ofType(JwtAuthenticationToken.class)
                .filter(this::isShared)
                .hasElement()
                .flatMap(shared -> shared ? forbidden(exchange) : chain.filter(exchange));
    }

    private static boolean changesALogin(ServerHttpRequest request) {
        String path = request.getPath().value();
        return !HttpMethod.GET.equals(request.getMethod())
                && (path.startsWith("/api/v1/auth/change-password") || path.startsWith("/api/v1/wallet/pin"));
    }

    private boolean isShared(JwtAuthenticationToken login) {
        String email = login.getToken().getClaimAsString("email");
        return email == null || email.toLowerCase(Locale.ROOT).endsWith(sharedDomain);
    }

    private static Mono<Void> forbidden(ServerWebExchange exchange) {
        var response = exchange.getResponse();
        response.setStatusCode(HttpStatus.FORBIDDEN);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(BODY.getBytes(StandardCharsets.UTF_8))));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 2;
    }
}
