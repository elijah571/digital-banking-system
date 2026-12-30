package org.elibanking.apigateway.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** The staff logins of the demo are public, so they never show the real email of a visitor. */
class HiddenEmailsFilterTest {

    private static final String BODY = "[{\"email\":\"Jane.O'Neil+x@gmail.com\",\"fullName\":\"Zoë\"},{\"email\":\"ada@demo.elipay.example\"}]";

    private final HiddenEmailsFilter filter = new HiddenEmailsFilter("demo.elipay.example");

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "person@gmail.com | p***@gmail.com",
            "Approved access of person@gmail.com, by risk@demo.elipay.example | Approved access of p***@gmail.com, by risk@demo.elipay.example",
            "mailto:a@b.co | mailto:a***@b.co",
            "x@demo.elipay.example.evil.com | x***@demo.elipay.example.evil.com",
            "no address @ here | no address @ here"})
    void hidesOnlyRealEmails(String text, String expected) {
        assertEquals(expected, filter.hideEmails(text));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"phone\":\"08012345678\"} | {\"phone\":\"080*****678\"}",
            "{\"phone\":\"+447911123456\"} | {\"phone\":\"+44*****456\"}",
            "{\"accountNumber\":\"4155550123\",\"phone\" : \"4155550123\"} | {\"accountNumber\":\"4155550123\",\"phone\" : \"415*****123\"}",
            "{\"phone\":null,\"status\":\"ACTIVE\"} | {\"phone\":null,\"status\":\"ACTIVE\"}",
            "call +2348012345678 | call +23480*****678",
            "account 0123456785 | account 0123456785",
            "id 16e069d5-7ce3-4ed5-9136-a08012345678 | id 16e069d5-7ce3-4ed5-9136-a08012345678"})
    void hidesPhoneNumbers(String text, String expected) {
        assertEquals(expected, filter.hideEmails(text));
    }

    @Test
    void shortensTheNamesInTheStaffListOfPayouts() {
        assertEquals("{\"destinationAccountName\":\"NGOZI A*** E***\",\"state\":\"SENT TO BANK\"}",
                HiddenEmailsFilter.hidePayees("{\"destinationAccountName\":\"NGOZI ADA EZE\",\"state\":\"SENT TO BANK\"}"));
        String simulated = "{\"destinationAccountName\":\"SIMULATED ACCOUNT 6785\"}";
        assertEquals(simulated, HiddenEmailsFilter.hidePayees(simulated));
        assertEquals("{\"destinationAccountName\":null}", HiddenEmailsFilter.hidePayees("{\"destinationAccountName\":null}"));
    }

    @Test
    void aSharedLoginCannotSearchInTheHiddenEmails() {
        assertEquals("q=jane%40gm&page=0&contacts=false", queryOf("support@demo.elipay.example", "q=jane%40gm&contacts=true&page=0"));
        assertEquals("q=jane%40gm&contacts=true&page=0", queryOf("jane@gmail.com", "q=jane%40gm&contacts=true&page=0"));
        assertEquals("limit=50", queryOf("support@demo.elipay.example", "limit=50"));
    }

    private String queryOf(String email, String query) {
        var request = MockServerHttpRequest.method(org.springframework.http.HttpMethod.GET, java.net.URI.create("/api/v1/users?" + query)).header(SharedLoginsFilter.FROM_INTERNET, "1");
        var jwt = Jwt.withTokenValue("t").header("alg", "ES256").subject("user-1").claim("email", email).build();
        var exchange = MockServerWebExchange.from(request.build()).mutate().principal(Mono.<Principal>just(new JwtAuthenticationToken(jwt))).build();
        var seen = new java.util.concurrent.atomic.AtomicReference<String>();
        filter.filter(exchange, next -> {
            seen.set(next.getRequest().getURI().getRawQuery());
            return Mono.empty();
        }).block();
        return seen.get();
    }

    @Test
    void aLongTextWithoutAnEmailIsFast() {
        String text = "a".repeat(300_000);
        assertEquals(text, assertTimeoutPreemptively(Duration.ofSeconds(2), () -> filter.hideEmails(text)));
    }

    @Test
    void aSharedLoginGetsHiddenEmailsInAnAnswerOfManyParts() {
        assertEquals(BODY.replace("Jane.O'Neil+x@", "J***@"), answer("support@demo.elipay.example", true));
    }

    @Test
    void aVisitorAndTheInsideOfTheNetworkGetTheAnswerAsItIs() {
        assertEquals(BODY, answer("jane@gmail.com", true));
        assertEquals(BODY, answer("admin1@demo.elipay.example", false));
    }

    private String answer(String email, boolean internet) {
        var request = MockServerHttpRequest.get("/api/v1/users");
        if (internet) request.header(SharedLoginsFilter.FROM_INTERNET, "1");
        var jwt = Jwt.withTokenValue("t").header("alg", "ES256").subject("user-1").claim("email", email).build();
        var mock = MockServerWebExchange.from(request.build());
        var exchange = mock.mutate().principal(Mono.<Principal>just(new JwtAuthenticationToken(jwt))).build();
        filter.filter(exchange, next -> {
            var response = next.getResponse();
            byte[] bytes = BODY.getBytes(StandardCharsets.UTF_8);
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
            response.getHeaders().setContentLength(bytes.length);
            return response.writeWith(Flux.range(0, bytes.length).map(i -> response.bufferFactory().wrap(new byte[]{bytes[i]})));
        }).block();
        String body = mock.getResponse().getBodyAsString().block();
        assertEquals(body.getBytes(StandardCharsets.UTF_8).length, mock.getResponse().getHeaders().getContentLength());
        return body;
    }
}
