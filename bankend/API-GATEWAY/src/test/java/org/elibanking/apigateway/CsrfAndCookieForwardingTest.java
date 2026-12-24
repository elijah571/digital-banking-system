package org.elibanking.apigateway;

import org.elibanking.common.testsupport.TestServiceKeys;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CSRF enforcement and cookie forwarding at the gateway for the cookie-based auth transport (migration #1, #19).
 *
 * <p>The gateway is the single entry point, so the CSRF double-submit + Origin allowlist live here
 * ({@code CsrfValidationFilter}). These tests drive the real gateway against a stub upstream and check who is let
 * through and that the {@code Cookie} header (incl. the HttpOnly refresh cookie) reaches the upstream unstripped.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC,
                "CORS_ALLOWED_ORIGINS=http://localhost:3000,http://localhost:5173"
        })
@Import(TestcontainersConfiguration.class)
class CsrfAndCookieForwardingTest {

    private static final String ALLOWED_ORIGIN = "http://localhost:3000";
    private static final String TOKEN = "double-submit-token-value";
    /** A mutating, authenticated route that is NOT on the CSRF exempt list. */
    private static final String MUTATING = "/api/v1/transactions";

    private static final Queue<Upstream> RECEIVED = new ConcurrentLinkedQueue<>();
    private static final HttpServer UPSTREAM = startUpstream();

    record Upstream(String method, String path, String cookie) {
    }

    @LocalServerPort
    int port;

    private RestClient client;

    @DynamicPropertySource
    static void upstreams(DynamicPropertyRegistry registry) {
        String url = "http://localhost:" + UPSTREAM.getAddress().getPort();
        registry.add("TRANSACTION_SERVICE_URL", () -> url);
        registry.add("AUTH_SERVICE_URL", () -> url);
    }

    @BeforeEach
    void setUp() {
        RECEIVED.clear();
        client = RestClient.create("http://localhost:" + port);
    }

    @Test
    void aMutatingRequestWithoutTheCsrfHeaderIsRejectedAndNeverReachesTheUpstream() {
        int status = call(HttpMethod.POST, MUTATING, h -> {
            h.setBearerAuth(AdminRoutesTest.token("user-1", "USER"));
            h.add("Cookie", "XSRF-TOKEN=" + TOKEN);
            h.add("Origin", ALLOWED_ORIGIN);
            // no X-XSRF-TOKEN header
        });
        assertEquals(403, status);
        assertTrue(RECEIVED.isEmpty(), "CSRF is rejected before routing");
    }

    @Test
    void aMutatingRequestWhereHeaderDoesNotMatchCookieIsRejected() {
        int status = call(HttpMethod.POST, MUTATING, h -> {
            h.setBearerAuth(AdminRoutesTest.token("user-1", "USER"));
            h.add("Cookie", "XSRF-TOKEN=" + TOKEN);
            h.add("X-XSRF-TOKEN", "a-different-value");
            h.add("Origin", ALLOWED_ORIGIN);
        });
        assertEquals(403, status);
        assertTrue(RECEIVED.isEmpty());
    }

    @Test
    void aMutatingRequestFromADisallowedOriginIsRejected() {
        int status = call(HttpMethod.POST, MUTATING, h -> {
            h.setBearerAuth(AdminRoutesTest.token("user-1", "USER"));
            h.add("Cookie", "XSRF-TOKEN=" + TOKEN);
            h.add("X-XSRF-TOKEN", TOKEN);
            h.add("Origin", "https://evil.example.com");
        });
        assertEquals(403, status);
        assertTrue(RECEIVED.isEmpty());
    }

    @Test
    void aValidDoubleSubmitFromAnAllowedOriginPassesThroughAndForwardsTheCookie() {
        int status = call(HttpMethod.POST, MUTATING, h -> {
            h.setBearerAuth(AdminRoutesTest.token("user-1", "USER"));
            h.add("Cookie", "XSRF-TOKEN=" + TOKEN + "; refresh_token=opaque-refresh-value");
            h.add("X-XSRF-TOKEN", TOKEN);
            h.add("Origin", ALLOWED_ORIGIN);
        });
        assertEquals(200, status);
        Upstream seen = RECEIVED.poll();
        assertEquals("POST", seen.method());
        assertTrue(seen.cookie() != null && seen.cookie().contains("refresh_token=opaque-refresh-value"),
                "the gateway forwards the refresh cookie to the upstream unstripped");
    }

    @Test
    void aSafeGetSkipsCsrfEvenWithNoToken() {
        // Use an authenticated-only transactions subpath (not the admin-gated exact `/api/v1/transactions`, which
        // needs TRANSACTIONS_READ): here the ONLY thing that could block the request is CSRF, which must not apply
        // to safe methods. Reaching the stub upstream therefore proves the filter skipped GET.
        int status = call(HttpMethod.GET, "/api/v1/transactions/mine", h -> h.setBearerAuth(AdminRoutesTest.token("user-1", "USER")));
        assertEquals(200, status, "GET is a safe method and is not subject to CSRF");
        assertEquals("GET", RECEIVED.poll().method());
    }

    @Test
    void loginIsExemptFromCsrfBecauseNoXsrfCookieCanExistYet() {
        // No X-XSRF-TOKEN header; login must still be reachable (it is where the XSRF cookie is first issued).
        int status = call(HttpMethod.POST, "/api/v1/auth/login", h -> h.add("Origin", ALLOWED_ORIGIN));
        assertEquals(200, status);
        assertEquals("/api/v1/auth/login", RECEIVED.poll().path());
    }

    // ------------------------------------------------------------------ helpers

    private int call(HttpMethod method, String uri, java.util.function.Consumer<org.springframework.http.HttpHeaders> headers) {
        ResponseEntity<String> entity = client.method(method).uri(uri)
                .headers(headers)
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, res) -> { })
                .toEntity(String.class);
        return entity.getStatusCode().value();
    }

    private static HttpServer startUpstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", CsrfAndCookieForwardingTest::record);
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void record(HttpExchange exchange) throws IOException {
        RECEIVED.add(new Upstream(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                exchange.getRequestHeaders().getFirst("Cookie")));
        byte[] body = "{\"upstream\":true}".getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
