package org.elibanking.apigateway.security;

import org.reactivestreams.Publisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * In the public demo anybody can sign in as a staff member, and visitors sign up with their real email. So every answer to a shared
 * login ({@code SHARED_LOGINS_DOMAIN}) hides the emails of other people: person@gmail.com becomes p***@gmail.com. This is done here, in
 * one place, so a new staff page cannot forget it.
 */
@Component
@ConditionalOnExpression("!'${demo.shared-logins-domain:}'.isBlank()")
public class HiddenEmailsFilter implements GlobalFilter, Ordered {

    private final String sharedDomain;
    private final Pattern realEmail;

    public HiddenEmailsFilter(@Value("${demo.shared-logins-domain}") String domain) {
        String shared = domain.trim().toLowerCase(Locale.ROOT);
        this.sharedDomain = "@" + shared;
        // Possessive, so a long text without an @ costs no more than one look at each letter.
        this.realEmail = Pattern.compile("(?<![^\\s\"'<>(),;:\\\\=])([^\\s\"<>(),;:\\\\=@])[^\\s\"<>(),;:\\\\=@]*+@(?!"
                + Pattern.quote(shared) + "(?![A-Za-z0-9.-]))", Pattern.CASE_INSENSITIVE);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!exchange.getRequest().getHeaders().containsHeader(SharedLoginsFilter.FROM_INTERNET)) {
            return chain.filter(exchange);
        }
        return exchange.getPrincipal()
                .ofType(JwtAuthenticationToken.class)
                .map(this::isShared)
                .defaultIfEmpty(false)
                .flatMap(shared -> chain.filter(shared ? hidden(exchange) : exchange));
    }

    private boolean isShared(JwtAuthenticationToken login) {
        String email = login.getToken().getClaimAsString("email");
        return email == null || email.toLowerCase(Locale.ROOT).endsWith(sharedDomain);
    }

    private ServerWebExchange hidden(ServerWebExchange exchange) {
        var response = new ServerHttpResponseDecorator(exchange.getResponse()) {
            @Override
            public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
                return DataBufferUtils.join(Flux.from(body)).flatMap(joined -> {
                    byte[] bytes = new byte[joined.readableByteCount()];
                    joined.read(bytes);
                    DataBufferUtils.release(joined);
                    byte[] safe = isText(getHeaders()) ? hideEmails(new String(bytes, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8) : bytes;
                    getHeaders().setContentLength(safe.length);
                    return super.writeWith(Mono.just(bufferFactory().wrap(safe)));
                });
            }

            @Override
            public Mono<Void> writeAndFlushWith(Publisher<? extends Publisher<? extends DataBuffer>> body) {
                return writeWith(Flux.from(body).concatMap(part -> part));
            }
        };
        return exchange.mutate().response(response).build();
    }

    private static boolean isText(HttpHeaders headers) {
        var type = headers.getContentType();
        return type == null || "text".equals(type.getType()) || type.getSubtype().contains("json") || type.getSubtype().contains("xml");
    }

    String hideEmails(String text) {
        return realEmail.matcher(text).replaceAll("$1***@");
    }

    /** Before the filter that writes the answer of the service, so that it writes into the decorated response. */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 3;
    }
}
