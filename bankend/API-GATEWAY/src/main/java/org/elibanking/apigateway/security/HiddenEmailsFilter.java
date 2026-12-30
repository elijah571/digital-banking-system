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
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * In the public demo anybody can sign in as a staff member, and visitors sign up with their real email. So every answer to a shared
 * login ({@code SHARED_LOGINS_DOMAIN}) hides the emails of other people, and all phone numbers: person@gmail.com becomes p***@gmail.com.
 * This is done here, in one place, so a new staff page cannot forget it. The search of the staff lists then also does not look in emails
 * and phone numbers, or a visitor could find a hidden email one letter at a time. In the staff list of payouts, the names of the people
 * at other banks are shortened too: a sender sees the whole name, but a login that everybody has must not collect them.
 */
@Component
@ConditionalOnExpression("!'${demo.shared-logins-domain:}'.isBlank()")
public class HiddenEmailsFilter implements GlobalFilter, Ordered {

    /** A Nigerian phone number in any text: 08012345678 becomes 080*****678. Account numbers have ten digits, so they stay. */
    private static final Pattern PHONE = Pattern.compile("(?<![\\w.+-])((?:\\+?234|0)[789]\\d)\\d{5}(\\d{3})(?![\\w.-])");

    /** The phone field of an account, whatever country it is from. Without the name of the field, some look like an account number. */
    private static final Pattern PHONE_FIELD = Pattern.compile("(\"phone\"\\s*:\\s*\"[^\"]{0,3})[^\"]*?([^\"]{0,3}\")");

    private static final Pattern PAYEE = Pattern.compile("(\"destinationAccountName\"\\s*:\\s*\")(?!SIMULATED )([^\"\\\\]*)\"");
    private static final Pattern LATER_WORD = Pattern.compile("(?<=\\s)(\\S)\\S*");
    private static final String STAFF_PATH = "/api/v1/admin/";
    private static final String CONTACTS = "contacts";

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
        return SharedLoginsFilter.isPublic(login, sharedDomain);
    }

    private ServerWebExchange hidden(ServerWebExchange original) {
        ServerWebExchange exchange = original.getRequest().getQueryParams().containsKey("q") ? withoutContacts(original) : original;
        boolean staffPath = exchange.getRequest().getPath().value().startsWith(STAFF_PATH);
        var response = new ServerHttpResponseDecorator(exchange.getResponse()) {
            @Override
            public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
                return DataBufferUtils.join(Flux.from(body)).flatMap(joined -> {
                    byte[] bytes = new byte[joined.readableByteCount()];
                    joined.read(bytes);
                    DataBufferUtils.release(joined);
                    byte[] safe = isText(getHeaders()) ? hide(new String(bytes, StandardCharsets.UTF_8), staffPath).getBytes(StandardCharsets.UTF_8) : bytes;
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

    private static ServerWebExchange withoutContacts(ServerWebExchange exchange) {
        var uri = UriComponentsBuilder.fromUri(exchange.getRequest().getURI()).replaceQueryParam(CONTACTS, "false").build(true).toUri();
        return exchange.mutate().request(exchange.getRequest().mutate().uri(uri).build()).build();
    }

    private String hide(String text, boolean staffPath) {
        String safe = hideEmails(text);
        return staffPath ? hidePayees(safe) : safe;
    }

    /** NGOZI ADA EZE becomes NGOZI A*** E***. */
    static String hidePayees(String text) {
        return PAYEE.matcher(text).replaceAll(found -> Matcher.quoteReplacement(
                found.group(1) + LATER_WORD.matcher(found.group(2)).replaceAll("$1***") + '"'));
    }

    private static boolean isText(HttpHeaders headers) {
        var type = headers.getContentType();
        return type == null || "text".equals(type.getType()) || type.getSubtype().contains("json") || type.getSubtype().contains("xml");
    }

    String hideEmails(String text) {
        String safe = realEmail.matcher(text).replaceAll("$1***@");
        return PHONE.matcher(PHONE_FIELD.matcher(safe).replaceAll("$1*****$2")).replaceAll("$1*****$2");
    }

    /** Before the filter that writes the answer of the service, so that it writes into the decorated response. */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 3;
    }
}
