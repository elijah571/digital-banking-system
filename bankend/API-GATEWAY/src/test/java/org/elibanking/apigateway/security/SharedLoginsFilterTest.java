package org.elibanking.apigateway.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.security.Principal;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The logins that everybody shares keep their password and PIN. A visitor's own login can change them. */
class SharedLoginsFilterTest {

    private final SharedLoginsFilter filter = new SharedLoginsFilter("demo.elipay.example");

    @ParameterizedTest
    @CsvSource({
            "PUT,  /api/v1/wallet/pin,           Ada@demo.elipay.example,       true,  false",
            "POST, /api/v1/wallet/pin/otp,       ada@demo.elipay.example,       true,  false",
            "PUT,  /api/v1/wallet/p%69n,         ada@demo.elipay.example,       true,  false",
            "POST, /api/v1/auth/change-password, risk@demo.elipay.example,      true,  false",
            "POST, /api/v1/accounts/verification/identity, ada@demo.elipay.example, true, false",
            "POST, /api/v1/accounts/verification/%75pgrade, ada@demo.elipay.example, true, false",
            "GET,  /api/v1/accounts/verification, ada@demo.elipay.example,      true,  true",
            "POST, /api/v1/accounts/verification/identity, person@gmail.com,    true,  true",
            "PUT,  /api/v1/wallet/pin,           visitor-1@visitor.elipay.example, true, true",
            "POST, /api/v1/auth/change-password, visitor-1@visitor.elipay.example, true, true",
            "PUT,  /api/v1/wallet/pin,           ada@demo.elipay.example,       false, true",
            "POST, /api/v1/transactions,         ada@demo.elipay.example,       true,  true"})
    void onlySharedLoginsFromTheInternetAreRefused(String method, String path, String email, boolean internet, boolean passes) {
        assertEquals(passes, passes(method, path, email, internet));
    }

    @Test
    void aLoginWithoutAnEmailIsRefused() {
        assertEquals(false, passes("PUT", "/api/v1/wallet/pin", null, true));
    }

    private boolean passes(String method, String path, String email, boolean internet) {
        MockServerHttpRequest.BodyBuilder request = MockServerHttpRequest.method(HttpMethod.valueOf(method), java.net.URI.create(path));
        if (internet) request.header(SharedLoginsFilter.FROM_INTERNET, "1");
        Jwt.Builder jwt = Jwt.withTokenValue("t").header("alg", "ES256").subject("user-1");
        if (email != null) jwt.claim("email", email);
        ServerWebExchange exchange = MockServerWebExchange.builder(request.build()).build().mutate()
                .principal(Mono.<Principal>just(new JwtAuthenticationToken(jwt.build()))).build();
        AtomicBoolean reached = new AtomicBoolean();
        filter.filter(exchange, next -> Mono.fromRunnable(() -> reached.set(true))).block();
        if (!reached.get()) assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        return reached.get();
    }
}
