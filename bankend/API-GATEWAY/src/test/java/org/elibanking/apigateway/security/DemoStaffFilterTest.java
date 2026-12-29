package org.elibanking.apigateway.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The shared demo staff work only on the made-up customers. 1111111111 is Ada, and 2222222222 is a real person. */
class DemoStaffFilterTest {

    private HttpStatus servicesAnswer = HttpStatus.OK;
    private List<String> roles = List.of();
    private final DemoStaffFilter filter = new DemoStaffFilter("demo.elipay.example", "http://a", "http://t", "http://w",
            WebClient.builder().exchangeFunction(this::service).build());

    @ParameterizedTest
    @CsvSource({
            "PUT,   /api/v1/accounts/1111111111/block,                                    200",
            "PUT,   /api/v1/accounts/2222222222/block,                                    403",
            "PUT,   /api/v1/accounts/2222222222/%62lock,                                  403",
            "PUT,   /api/v1/accounts/3333333333/block,                                    409",
            "POST,  /api/v1/accounts/unblock-requests?accountNumber=1111111111&reason=x,  200",
            "POST,  /api/v1/accounts/unblock-requests?accountNumber=2222222222&reason=x,  403",
            "POST,  /api/v1/accounts/unblock-requests?accountNumber=1111111111&accountNumber=2222222222, 403",
            "POST,  /api/v1/accounts/unblock-requests,                                    403",
            "POST,  /api/v1/accounts/unblock-requests/1/approve,                          200",
            "POST,  /api/v1/accounts/unblock-requests/2/approve,                          403",
            "POST,  /api/v1/accounts/unblock-requests/2/reject?reason=x,                  403",
            "POST,  /api/v1/accounts/unblock-requests/9/approve,                          409",
            "POST,  /api/v1/transactions/1/risk-review?outcome=SAFE&note=x,               200",
            "POST,  /api/v1/transactions/2/risk-review?outcome=FRAUD&note=x,              403",
            "POST,  /api/v1/wallet/withdrawals/1/approve,                                 200",
            "POST,  /api/v1/wallet/withdrawals/2/approve,                                 403",
            "POST,  /api/v1/wallet/payouts/2/reject,                                      403",
            "POST,  /api/v1/admin/payouts/2/cancel-and-refund,                            403",
            "PUT,   /api/v1/admin/accounts/1111111111/credit,                             403",
            "PATCH, /api/v1/users/7,                                                      403",
            "POST,  /api/v1/accounts/verification/admin/reviews/1?type=IDENTITY&approve=true, 200",
            "POST,  /api/v1/accounts/verification/admin/reviews/2?type=IDENTITY&approve=true, 403",
            "POST,  /api/v1/accounts/verification/admin/reviews/7,                        409",
            "POST,  /api/v1/accounts/verification/admin/other,                            403",
            "GET,   /api/v1/accounts/2222222222,                                          200",
            "POST,  /api/v1/transactions,                                                 200",
            "POST,  /api/v1/wallet/withdrawals/2/cancel,                                  200",
            "POST,  /api/v1/accounts/me/freeze,                                           200"})
    void sharedStaffChangeOnlyTheMadeUpCustomers(String method, String uri, int status) {
        assertEquals(status, call(method, uri, "risk@demo.elipay.example", true));
    }

    @Test
    void aRealPersonAndTheInsideOfTheNetworkAreNotTouched() {
        assertEquals(200, call("PUT", "/api/v1/accounts/2222222222/block", "boss@gmail.com", true));
        assertEquals(200, call("PUT", "/api/v1/accounts/2222222222/block", "admin1@demo.elipay.example", false));
    }

    @Test
    void theSuperAdminsOfTheOwnerCanDoTheirWork() {
        roles = List.of("ROLE_SUPER_ADMIN");
        assertEquals(200, call("PUT", "/api/v1/accounts/2222222222/block", "admin1@demo.elipay.example", true));
        assertEquals(200, call("PUT", "/api/v1/admin/accounts/2222222222/credit", "admin1@demo.elipay.example", true));
        roles = List.of("ROLE_RISK_ANALYST");
        assertEquals(403, call("PUT", "/api/v1/accounts/2222222222/block", "risk@demo.elipay.example", true));
    }

    @Test
    void whenTheOwnerIsNotKnownTheAnswerIsNo() {
        servicesAnswer = HttpStatus.INTERNAL_SERVER_ERROR;
        assertEquals(503, call("PUT", "/api/v1/accounts/1111111111/block", "risk@demo.elipay.example", true));
        servicesAnswer = HttpStatus.FORBIDDEN;
        assertEquals(403, call("PUT", "/api/v1/accounts/1111111111/block", "risk@demo.elipay.example", true));
    }

    private Mono<ClientResponse> service(ClientRequest request) {
        assertEquals("Bearer t", request.headers().getFirst("Authorization"));
        String url = request.url().toString();
        String body = switch (request.url().getPath()) {
            case "/api/v1/accounts/1111111111" -> "{\"email\":\"Ada@demo.elipay.example\"}";
            case "/api/v1/accounts/2222222222" -> "{\"email\":\"person@gmail.com\"}";
            case "/api/v1/accounts/unblock-requests" -> rows("id", "accountNumber");
            case "/api/v1/accounts/verification/admin/reviews" -> rows("ownerId", "accountNumber");
            case "/api/v1/transactions/risk-alerts" -> url.contains("reviewed=false") ? rows("id", "senderAccountNumber") : "[]";
            case "/api/v1/admin/payouts" -> url.contains("PENDING_APPROVAL") ? "[]" : rows("payoutId", "accountNumber");
            default -> null;
        };
        HttpStatus status = body == null ? HttpStatus.NOT_FOUND : servicesAnswer;
        return Mono.just(ClientResponse.create(status).header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .body(body == null ? "{}" : body).build());
    }

    private static String rows(String id, String account) {
        return "[{\"%s\":1,\"%s\":\"1111111111\"},{\"%s\":2,\"%s\":\"2222222222\"}]".formatted(id, account, id, account);
    }

    /** 200 means that the call goes on to the service. */
    private int call(String method, String uri, String email, boolean internet) {
        MockServerHttpRequest.BodyBuilder request = MockServerHttpRequest.method(HttpMethod.valueOf(method), URI.create(uri));
        if (internet) request.header(SharedLoginsFilter.FROM_INTERNET, "1");
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "ES256").subject("user-1").claim("email", email).claim("roles", roles).build();
        ServerWebExchange exchange = MockServerWebExchange.builder(request.build()).build().mutate()
                .principal(Mono.<Principal>just(new JwtAuthenticationToken(jwt))).build();
        AtomicBoolean reached = new AtomicBoolean();
        filter.filter(exchange, next -> Mono.fromRunnable(() -> reached.set(true))).block();
        return reached.get() ? 200 : exchange.getResponse().getStatusCode().value();
    }
}
