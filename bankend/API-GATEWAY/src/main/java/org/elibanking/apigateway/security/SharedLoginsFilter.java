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
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * The public demo has logins that everybody shares ({@code SHARED_LOGINS_DOMAIN}). A visitor must not change their password or PIN,
 * or the next visitor is locked out, and must not send identity papers, because all demo staff see them. Visitors who signed up themselves can. The demo's public web server marks every call from the
 * internet with {@link #FROM_INTERNET}; the demo-keeper calls the gateway inside of the network, and still sets these PINs.
 */
@Component
@ConditionalOnExpression("!'${demo.shared-logins-domain:}'.isBlank()")
public class SharedLoginsFilter implements GlobalFilter, Ordered {

    public static final String FROM_INTERNET = "X-From-Internet";
    private static final String BODY = "{\"title\":\"Forbidden\",\"status\":403,\"detail\":"
            + "\"Everybody can use this login, so its password and PIN stay the same, and it cannot send identity papers. Create your own demo account to try this.\"}";

    // Patterns, because they also know a path with escaped letters, such as /wallet/p%69n.
    private static final List<PathPattern> CHANGES = Stream.of("/api/v1/auth/change-password/**", "/api/v1/wallet/pin/**",
                    "/api/v1/accounts/verification/identity", "/api/v1/accounts/verification/upgrade")
            .map(PathPatternParser.defaultInstance::parse).toList();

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
        return !HttpMethod.GET.equals(request.getMethod())
                && CHANGES.stream().anyMatch(pattern -> pattern.matches(request.getPath().pathWithinApplication()));
    }

    private boolean isShared(JwtAuthenticationToken login) {
        String email = login.getToken().getClaimAsString("email");
        return email == null || email.toLowerCase(Locale.ROOT).endsWith(sharedDomain);
    }

    /** A login whose password is public. The super admins have the same email domain, but only the owner of the demo has their passwords. */
    static boolean isPublic(JwtAuthenticationToken login, String sharedDomain) {
        List<String> roles = login.getToken().getClaimAsStringList("roles");
        if (roles != null && roles.contains("ROLE_SUPER_ADMIN")) return false;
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
