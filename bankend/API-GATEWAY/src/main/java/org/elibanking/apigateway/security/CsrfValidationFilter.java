package org.elibanking.apigateway.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/**
 * CSRF protection for the cookie-based auth transport (migration #1), enforced at the gateway — the single entry
 * point — so every service behind it is covered in one place.
 *
 * <p>Two independent checks on state-changing requests (POST/PUT/PATCH/DELETE) under {@code /api/**}:
 * <ol>
 *   <li><b>Double-submit:</b> the request must carry the {@code X-XSRF-TOKEN} header and it must equal the
 *       {@code XSRF-TOKEN} cookie (set by auth-service on login/refresh). A cross-site attacker can make the browser
 *       send the cookie but cannot read it to echo it in the header.</li>
 *   <li><b>Origin / Referer allowlist:</b> if an {@code Origin} (or, failing that, {@code Referer}) header is present,
 *       its origin must be in the configured allowlist (shared with CORS). This blocks forged requests whose browser
 *       attaches an off-site Origin.</li>
 * </ol>
 *
 * <p>GET/HEAD/OPTIONS are safe and skip CSRF. A small set of bootstrap / machine-to-machine POST routes are exempt,
 * because no browser {@code XSRF-TOKEN} cookie can exist for them yet (login/register/reset) or they are signed
 * server-to-server callbacks with no browser session (payment / Monnify webhooks).
 *
 * <p>CSRF only threatens <em>cookie-borne</em> credentials: a browser attaches cookies to cross-site requests
 * automatically, but it cannot forge an {@code Authorization: Bearer} header cross-site. So a request that carries no
 * cookies at all (a pure bearer-token API client — Postman, admin tooling, service-to-service) is not a CSRF vector
 * and is skipped. The check engages as soon as any cookie is present, which is exactly the browser cookie-session case.
 */
@Component
public class CsrfValidationFilter implements WebFilter, Ordered {

    public static final String CSRF_COOKIE = "XSRF-TOKEN";
    public static final String CSRF_HEADER = "X-XSRF-TOKEN";

    /** POST routes that precede any XSRF cookie, or are signed server-to-server callbacks. Exact-match paths. */
    private static final Set<String> EXEMPT_PATHS = Set.of(
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            "/api/v1/auth/verify-email",
            "/api/v1/auth/resend-verification",
            "/api/v1/auth/forgot-password",
            "/api/v1/auth/reset-password",
            "/api/v1/payments/webhook",
            "/api/v1/webhooks/monnify");

    private static final AntPathMatcher PATHS = new AntPathMatcher();

    private final List<String> allowedOrigins;

    public CsrfValidationFilter(@Value("${CORS_ALLOWED_ORIGINS:http://localhost:3000,http://localhost:5173}") String origins) {
        this.allowedOrigins = List.of(origins.split("\\s*,\\s*"));
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        if (!requiresCsrf(request)) {
            return chain.filter(exchange);
        }
        // No cookies at all => pure bearer-token client (Postman, admin tooling, service calls): not a CSRF vector.
        if (request.getCookies().isEmpty()) {
            return chain.filter(exchange);
        }

        String origin = originOf(request);
        if (origin != null && !allowedOrigins.contains(origin)) {
            return reject(exchange, "Request origin is not allowed");
        }

        String headerToken = request.getHeaders().getFirst(CSRF_HEADER);
        HttpCookie cookie = request.getCookies().getFirst(CSRF_COOKIE);
        String cookieToken = cookie == null ? null : cookie.getValue();
        if (headerToken == null || headerToken.isBlank() || !headerToken.equals(cookieToken)) {
            return reject(exchange, "Missing or invalid CSRF token");
        }
        return chain.filter(exchange);
    }

    private static boolean requiresCsrf(ServerHttpRequest request) {
        HttpMethod method = request.getMethod();
        boolean mutating = HttpMethod.POST.equals(method) || HttpMethod.PUT.equals(method)
                || HttpMethod.PATCH.equals(method) || HttpMethod.DELETE.equals(method);
        if (!mutating) {
            return false;
        }
        String path = request.getPath().value();
        if (!PATHS.match("/api/**", path)) {
            return false;
        }
        return !EXEMPT_PATHS.contains(path);
    }

    /** The scheme://host[:port] of the Origin header, or of the Referer if Origin is absent; null if neither is present. */
    private static String originOf(ServerHttpRequest request) {
        HttpHeaders headers = request.getHeaders();
        String origin = headers.getOrigin();
        if (origin != null && !origin.isBlank()) {
            return origin;
        }
        String referer = headers.getFirst(HttpHeaders.REFERER);
        if (referer == null || referer.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(referer);
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            String base = uri.getScheme() + "://" + uri.getHost();
            return uri.getPort() == -1 ? base : base + ":" + uri.getPort();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Mono<Void> reject(ServerWebExchange exchange, String detail) {
        var response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.empty();
        }
        response.setStatusCode(HttpStatus.FORBIDDEN);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        String body = "{\"type\":\"about:blank\",\"title\":\"Forbidden\",\"status\":403,\"detail\":\"" + detail
                + "\",\"instance\":\"" + exchange.getRequest().getPath().value() + "\"}";
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    /** After RequestIdFilter (which validates the correlation id) but before auth/routing. */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 2;
    }
}
