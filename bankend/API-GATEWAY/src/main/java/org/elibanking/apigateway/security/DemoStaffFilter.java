package org.elibanking.apigateway.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * In the public demo anybody can sign in as a staff member, and real people have accounts that stay. So a shared staff login
 * ({@code SHARED_LOGINS_DOMAIN}) can block, review or approve only for the made-up customers. For real people it can only look; the
 * private super admins do the work. This asks the services who owns the account, with the login of the caller. When the owner is not
 * known, the answer is no. Every other change that only staff can make is refused.
 */
@Slf4j
@Component
@ConditionalOnExpression("!'${demo.shared-logins-domain:}'.isBlank()")
public class DemoStaffFilter implements GlobalFilter, Ordered {

    static final String REAL_PERSON = "This belongs to a real person who signed up. The shared demo staff can look at it, but not change it. "
            + "Try this on Ada, Bola or Chidi.";
    private static final String NOT_WAITING = "This is not waiting for a decision any more";
    private static final String NOT_CHECKED = "The owner could not be checked right now. Please try again.";
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final ParameterizedTypeReference<Map<String, Object>> ROW = new ParameterizedTypeReference<>() {
    };

    private static final PathPattern BLOCK = path("/api/v1/accounts/{account}/block");
    private static final PathPattern ASK_UNBLOCK = path("/api/v1/accounts/unblock-requests");
    private static final PathPattern DECIDE_UNBLOCK = path("/api/v1/accounts/unblock-requests/{id}/{action}");
    private static final PathPattern REVIEW_PAPERS = path("/api/v1/accounts/verification/admin/reviews/{owner}");
    private static final PathPattern REVIEW_ALERT = path("/api/v1/transactions/{id}/risk-review");
    private static final List<PathPattern> DECIDE_PAYOUT = List.of(path("/api/v1/wallet/withdrawals/{id}/approve"),
            path("/api/v1/wallet/withdrawals/{id}/reject"), path("/api/v1/wallet/payouts/{id}/approve"),
            path("/api/v1/wallet/payouts/{id}/reject"), path("/api/v1/admin/payouts/{id}/{action}"));
    private static final List<PathPattern> OTHER_STAFF_WORK = List.of(path("/api/v1/admin/**"), path("/api/v1/users/**"),
            path("/api/v1/accounts/verification/admin/**"));

    private final String sharedDomain;
    private final WebClient client;
    private final String accounts;
    private final String transactions;
    private final String wallet;

    @Autowired
    public DemoStaffFilter(@Value("${demo.shared-logins-domain}") String domain,
                           @Value("${ACCOUNT_SERVICE_URL:http://localhost:8081}") String accounts,
                           @Value("${TRANSACTION_SERVICE_URL:http://localhost:8082}") String transactions,
                           @Value("${WALLET_SERVICE_URL:http://localhost:8087}") String wallet) {
        this(domain, accounts, transactions, wallet,
                WebClient.builder().codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(2 * 1024 * 1024)).build());
    }

    DemoStaffFilter(String domain, String accounts, String transactions, String wallet, WebClient client) {
        this.sharedDomain = "@" + domain.trim().toLowerCase(Locale.ROOT);
        this.accounts = accounts;
        this.transactions = transactions;
        this.wallet = wallet;
        this.client = client;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        if (List.of(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS).contains(request.getMethod())
                || !request.getHeaders().containsHeader(SharedLoginsFilter.FROM_INTERNET)) {
            return chain.filter(exchange);
        }
        return exchange.getPrincipal()
                .ofType(JwtAuthenticationToken.class)
                .filter(login -> SharedLoginsFilter.isPublic(login, sharedDomain))
                .flatMap(login -> refusal(request, login.getToken().getTokenValue()))
                .defaultIfEmpty(Refusal.NONE)
                .flatMap(refusal -> refusal == Refusal.NONE ? chain.filter(exchange) : answer(exchange, refusal));
    }

    private enum Refusal {
        NONE(null, null),
        REAL(HttpStatus.FORBIDDEN, REAL_PERSON),
        NOT_ALLOWED(HttpStatus.FORBIDDEN, "This login is not allowed to do this"),
        GONE(HttpStatus.CONFLICT, NOT_WAITING),
        UNKNOWN(HttpStatus.SERVICE_UNAVAILABLE, NOT_CHECKED);

        private final HttpStatus status;
        private final String detail;

        Refusal(HttpStatus status, String detail) {
            this.status = status;
            this.detail = detail;
        }
    }

    private Mono<Refusal> refusal(ServerHttpRequest request, String token) {
        // The patterns read the path like the routes and the services do, so %62lock is block here too.
        PathContainer path = request.getPath().pathWithinApplication();
        Mono<String> account = null;
        if (BLOCK.matches(path)) {
            account = Mono.just(variable(BLOCK, path, "account"));
        } else if (ASK_UNBLOCK.matches(path)) {
            List<String> numbers = request.getQueryParams().getOrDefault("accountNumber", List.of());
            if (numbers.size() != 1 || numbers.getFirst() == null) return Mono.just(Refusal.REAL);
            account = Mono.just(numbers.getFirst());
        } else if (DECIDE_UNBLOCK.matches(path)) {
            account = find(token, "id", variable(DECIDE_UNBLOCK, path, "id"), "accountNumber",
                    accounts + "/api/v1/accounts/unblock-requests?status=PENDING&limit=200");
        } else if (REVIEW_PAPERS.matches(path)) {
            // account-service gives a public login only the list of the made-up customers, so a real person is not found here.
            account = find(token, "ownerId", variable(REVIEW_PAPERS, path, "owner"), "accountNumber", accounts + "/api/v1/accounts/verification/admin/reviews");
        } else if (REVIEW_ALERT.matches(path)) {
            account = find(token, "id", variable(REVIEW_ALERT, path, "id"), "senderAccountNumber",
                    transactions + "/api/v1/transactions/risk-alerts?reviewed=false&limit=200",
                    transactions + "/api/v1/transactions/risk-alerts?reviewed=true&limit=200");
        } else {
            for (PathPattern payout : DECIDE_PAYOUT) {
                if (payout.matches(path)) {
                    account = find(token, "payoutId", variable(payout, path, "id"), "accountNumber",
                            wallet + "/api/v1/admin/payouts?state=PENDING_APPROVAL&limit=200",
                            wallet + "/api/v1/admin/payouts?state=REQUIRES_MANUAL_REVIEW&limit=200");
                    break;
                }
            }
        }
        if (account == null) {
            return Mono.just(OTHER_STAFF_WORK.stream().anyMatch(pattern -> pattern.matches(path)) ? Refusal.REAL : Refusal.NONE);
        }
        return account.flatMap(number -> ownerOf(number, token))
                .map(email -> isMadeUp(email) ? Refusal.NONE : Refusal.REAL)
                .defaultIfEmpty(Refusal.GONE)
                .timeout(TIMEOUT)
                .onErrorResume(WebClientResponseException.NotFound.class, none -> Mono.just(Refusal.GONE))
                .onErrorResume(WebClientResponseException.Forbidden.class, none -> Mono.just(Refusal.NOT_ALLOWED))
                .onErrorResume(failed -> {
                    log.warn("The owner for a demo staff action could not be checked: {}", failed.getClass().getSimpleName());
                    return Mono.just(Refusal.UNKNOWN);
                });
    }

    /** The account number of the row with this id, from the first list that has it. */
    private Mono<String> find(String token, String idField, String id, String accountField, String... lists) {
        return Flux.fromArray(lists)
                .concatMap(list -> client.get().uri(list).headers(headers -> headers.setBearerAuth(token)).retrieve().bodyToFlux(ROW))
                .filter(row -> id.equals(String.valueOf(row.get(idField))))
                .next()
                .map(row -> String.valueOf(row.get(accountField)));
    }

    private Mono<String> ownerOf(String accountNumber, String token) {
        if (!accountNumber.matches("\\d{10}")) return Mono.empty();
        return client.get().uri(accounts + "/api/v1/accounts/{number}", accountNumber).headers(headers -> headers.setBearerAuth(token))
                .retrieve().bodyToMono(ROW)
                .map(account -> String.valueOf(account.getOrDefault("email", "")));
    }

    private boolean isMadeUp(String email) {
        return email.toLowerCase(Locale.ROOT).endsWith(sharedDomain);
    }

    private static Mono<Void> answer(ServerWebExchange exchange, Refusal refusal) {
        var response = exchange.getResponse();
        response.setStatusCode(refusal.status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        String body = "{\"title\":\"" + refusal.status.getReasonPhrase() + "\",\"status\":" + refusal.status.value()
                + ",\"detail\":\"" + refusal.detail + "\"}";
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8))));
    }

    private static PathPattern path(String pattern) {
        return PathPatternParser.defaultInstance.parse(pattern);
    }

    private static String variable(PathPattern pattern, PathContainer path, String name) {
        return pattern.matchAndExtract(path).getUriVariables().get(name);
    }

    /** After the rate limits of the routes, because this asks other services. */
    @Override
    public int getOrder() {
        return 100;
    }
}
