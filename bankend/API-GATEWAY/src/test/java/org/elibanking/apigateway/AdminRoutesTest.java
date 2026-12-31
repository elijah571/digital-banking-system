package org.elibanking.apigateway;

import org.elibanking.common.security.ServiceKeys;
import org.elibanking.common.testsupport.TestServiceKeys;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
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
import org.elibanking.common.security.AdminRbac;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The gateway's admin route and the statement route, against a stub account-service. What is checked here is the gateway's
 * behaviour: who may reach a path, and what identity and headers the upstream receives. Ownership of a statement is checked
 * by account-service, so it is not tested here.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC)
@Import(TestcontainersConfiguration.class)
class AdminRoutesTest {

    private static final String RECONCILIATION = "/api/v1/admin/ledger/reconciliation";
    private static final String CREDIT = "/api/v1/admin/accounts/1234567890/credit";
    private static final String STATEMENT = "/api/v1/accounts/1234567890/statement";
    private static final String PAYOUT_REROUTE = "/api/v1/admin/payouts/42/reroute?provider=monnify";
    private static final String MONNIFY_WEBHOOK = "/api/v1/webhooks/monnify";

    /** Every request the stub received, in order. */
    private static final Queue<Upstream> RECEIVED = new ConcurrentLinkedQueue<>();
    private static final HttpServer UPSTREAM = startUpstream();

    record Upstream(String method, String path, String query, String authorization, String userId, String userRole,
                    String idempotencyKey, String requestId, String verifHash, String body) {
    }

    record Response(int status, String body, String requestId) {
    }

    @LocalServerPort
    int port;

    private RestClient client;

    @DynamicPropertySource
    static void accountService(DynamicPropertyRegistry registry) {
        registry.add("ACCOUNT_SERVICE_URL", () -> "http://localhost:" + UPSTREAM.getAddress().getPort());
        registry.add("TRANSACTION_SERVICE_URL", () -> "http://localhost:" + UPSTREAM.getAddress().getPort());
        registry.add("AUTH_SERVICE_URL", () -> "http://localhost:" + UPSTREAM.getAddress().getPort());
        registry.add("WALLET_SERVICE_URL", () -> "http://localhost:" + UPSTREAM.getAddress().getPort());
        registry.add("PAYMENT_SERVICE_URL", () -> "http://localhost:" + UPSTREAM.getAddress().getPort());
    }

    @BeforeEach
    void setUp() {
        RECEIVED.clear();
        client = RestClient.create("http://localhost:" + port);
    }

    @Test
    void theOldDollarPaymentIsClosedForEverybody() {
        String path = "/api/v1/payments/create-order";
        assertEquals(401, call(HttpMethod.POST, path, null).status());
        assertEquals(403, call(HttpMethod.POST, path, token("user-1", "USER")).status());
        assertTrue(RECEIVED.isEmpty(), "nothing reaches payment-service");
    }

    @Test
    void anUnauthenticatedAdminCallIsRejectedAndNeverReachesAccountService() {
        assertEquals(401, call(HttpMethod.GET, RECONCILIATION, null).status());
        assertTrue(RECEIVED.isEmpty(), "nothing reaches account-service without a token");
    }

    @Test
    void aUserIsForbiddenOnAdminRoutes() {
        String user = token("user-1", "USER");

        assertEquals(403, call(HttpMethod.GET, RECONCILIATION, user).status());
        assertEquals(403, call(HttpMethod.PUT, CREDIT + "?amount=1.00&reason=x", user, "Idempotency-Key", "k-1").status());
        assertEquals(403, call(HttpMethod.POST, PAYOUT_REROUTE, user).status());
        assertTrue(RECEIVED.isEmpty(), "nothing reaches account-service for a user");
    }

    /** A break-in at another service gives its key to a thief. That key must not make an admin login (SEC-2). */
    @Test
    void anAdminTokenSignedByAnotherServiceIsRefused() {
        for (String stolen : new String[]{TestServiceKeys.WALLET, TestServiceKeys.TRANSACTION, TestServiceKeys.PAYMENT}) {
            assertEquals(401, call(HttpMethod.GET, RECONCILIATION, token(stolen, "admin-1", "ADMIN")).status());
        }
        assertEquals(401, call(HttpMethod.GET, RECONCILIATION, "not-a-token").status());
        assertTrue(RECEIVED.isEmpty(), "nothing reaches account-service with a forged login");
    }

    @Test
    void payoutRerouteIsForwardedOnlyForAnAdminWithApprovalPermission() {
        Response response = call(HttpMethod.POST, PAYOUT_REROUTE, token("admin-1", "ADMIN"));
        assertEquals(200, response.status());
        Upstream seen = RECEIVED.poll();
        assertEquals("POST", seen.method());
        assertEquals("/api/v1/admin/payouts/42/reroute", seen.path());
        assertEquals("provider=monnify", seen.query());
    }

    @Test
    void theMonnifyWebhookRouteIsPublicAndForwardsToPaymentService() {
        Response response = call(HttpMethod.POST, MONNIFY_WEBHOOK, null);
        assertEquals(200, response.status());
        Upstream seen = RECEIVED.poll();
        assertEquals("POST", seen.method());
        assertEquals(MONNIFY_WEBHOOK, seen.path());
    }

    /** The approval of an admin credit or deduct goes to account-service, and only for a super admin (ADM-1). */
    @Test
    void adjustmentApprovalIsForSuperAdminsOnly() {
        approvalIsForSuperAdminsOnly("/api/v1/admin/adjustments/7/approve");
    }

    @Test
    void staffAccessApprovalIsForSuperAdminsOnly() {
        approvalIsForSuperAdminsOnly("/api/v1/users/access-requests/7/approve");
        approvalIsForSuperAdminsOnly("/api/v1/users/access-requests/7/reject");
    }

    @Test
    void unblockingAndRiskReviewsAreForStaffOnly() {
        approvalIsForSuperAdminsOnly("/api/v1/accounts/unblock-requests/7/approve");
        approvalIsForSuperAdminsOnly("/api/v1/accounts/unblock-requests/7/reject");
        approvalIsForSuperAdminsOnly("/api/v1/transactions/tx-7/risk-review");
        for (String list : List.of("/api/v1/accounts/unblock-requests", "/api/v1/transactions/risk-alerts")) {
            assertEquals(403, call(HttpMethod.GET, list, token("user-1", "USER")).status());
        }
        assertTrue(RECEIVED.isEmpty());
    }

    private void approvalIsForSuperAdminsOnly(String approve) {
        assertEquals(401, call(HttpMethod.POST, approve, null).status());
        assertEquals(403, call(HttpMethod.POST, approve, token("user-1", "USER")).status());
        assertTrue(RECEIVED.isEmpty());
        assertEquals(200, call(HttpMethod.POST, approve, token("admin-2", "ADMIN")).status());
        Upstream seen = RECEIVED.poll();
        assertEquals(approve, seen.path());
        assertEquals("admin-2", seen.userId());
    }

    /** Flutterwave has no login. payment-service checks verif-hash, so the header and the body must arrive unchanged (PAY-1). */
    @Test
    void theFlutterwaveWebhookIsPublicAndArrivesUnchanged() {
        String event = "{\"event\":\"transfer.completed\", \"data\":{\"reference\":\"out-000000000042\",\"status\":\"SUCCESSFUL\"} }";
        assertEquals(200, webhook("/webhooks/flutterwave", event, "verif-hash", "the-secret-hash", "X-User-Id", "admin-1").status());
        Upstream seen = RECEIVED.poll();
        assertEquals("POST", seen.method());
        assertEquals("/webhooks/flutterwave", seen.path());
        assertEquals("the-secret-hash", seen.verifHash());
        assertEquals(event, seen.body());
        assertNull(seen.userId(), "a caller cannot set a user id");
    }

    @Test
    void onlyTheExactWebhookIsOpen() {
        assertEquals(401, call(HttpMethod.GET, "/webhooks/flutterwave", null).status());
        for (String path : List.of("/webhooks", "/webhooks/other", "/webhooks/flutterwave/more", "/internal/v1/payouts", "/webhooks/flutterwave/../../internal/v1/payouts")) {
            int status = webhook(path, "{}").status();
            assertTrue(status == 401 || status == 404 || status == 400, path + " " + status);
        }
        assertTrue(RECEIVED.isEmpty(), "nothing else reaches a service");
    }

    @Test
    void aWebhookThatSaysItIsTooLargeIsRefused() throws Exception {
        try (var http = java.net.http.HttpClient.newHttpClient()) {   // this client sends Content-Length
            var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/webhooks/flutterwave"))
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString("x".repeat(300 * 1024))).build();
            assertEquals(413, http.send(request, java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode());
        }
        assertTrue(RECEIVED.isEmpty(), "nothing else reaches a service");
    }

    private Response webhook(String path, String body, String... headers) {
        ResponseEntity<String> entity = client.post().uri(path).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .headers(h -> {
                    for (int i = 0; i < headers.length; i += 2) {
                        h.set(headers[i], headers[i + 1]);
                    }
                })
                .body(body).retrieve().onStatus(HttpStatusCode::isError, (req, res) -> { }).toEntity(String.class);
        return new Response(entity.getStatusCode().value(), entity.getBody(), null);
    }

    @Test
    void anAdminReachesAccountServiceWithTheVerifiedIdentity() {
        String admin = token("admin-1", "ADMIN");

        Response response = call(HttpMethod.GET, RECONCILIATION, admin, "X-Request-Id", "gateway-test-123");
        assertEquals(200, response.status());
        assertEquals("gateway-test-123", response.requestId());

        Upstream seen = RECEIVED.poll();
        assertEquals("GET", seen.method());
        assertEquals(RECONCILIATION, seen.path());
        assertEquals("Bearer " + admin, seen.authorization(), "the token is forwarded for account-service to verify");
        assertEquals("admin-1", seen.userId());
        assertEquals("ADMIN", seen.userRole());
        assertEquals("gateway-test-123", seen.requestId());
    }

    @Test
    void aMissingRequestIdIsGeneratedForwardedAndReturned() {
        Response response = call(HttpMethod.GET, RECONCILIATION, token("admin-1", "ADMIN"));

        assertEquals(200, response.status());
        assertTrue(response.requestId() != null && response.requestId().matches("[0-9a-fA-F-]{36}"),
                "the gateway returns a generated UUID request id");
        assertEquals(response.requestId(), RECEIVED.poll().requestId(),
                "the same generated request id reaches account-service");
    }

    @Test
    void anInvalidRequestIdIsRejectedBeforeItReachesTheUpstream() {
        Response response = call(HttpMethod.GET, RECONCILIATION, token("admin-1", "ADMIN"),
                "X-Request-Id", "not a visible-id");

        assertEquals(400, response.status());
        assertTrue(RECEIVED.isEmpty());
    }

    @Test
    void adminCreditPassesThroughWithItsQueryAndIdempotencyKey() {
        String admin = token("admin-1", "ADMIN");

        assertEquals(200, call(HttpMethod.PUT, CREDIT + "?amount=50.00&reason=bonus", admin,
                "Idempotency-Key", "adj-42").status());

        Upstream seen = RECEIVED.poll();
        assertEquals("PUT", seen.method());
        assertEquals(CREDIT, seen.path());
        assertEquals("amount=50.00&reason=bonus", seen.query());
        assertEquals("adj-42", seen.idempotencyKey(), "account-service requires the key, so the gateway must forward it");
    }

    @Test
    void aForgedIdentityHeaderDoesNotElevateAUser() {
        String user = token("user-1", "USER");

        assertEquals(403, call(HttpMethod.GET, RECONCILIATION, user, "X-User-Role", "ADMIN").status(),
                "a client-sent role header is ignored; the token says USER");
        assertTrue(RECEIVED.isEmpty());

        assertEquals(200, call(HttpMethod.GET, STATEMENT, user, "X-User-Id", "admin-1", "X-User-Role", "ADMIN").status());
        Upstream seen = RECEIVED.poll();
        assertEquals("user-1", seen.userId(), "the gateway replaces the client's X-User-Id with the token's subject");
        assertEquals("USER", seen.userRole(), "the gateway replaces the client's X-User-Role with the token's role");
    }

    @Test
    void anAuditorCanReadAtTheGatewayButCannotUseAWriteRoute() {
        String auditor = auditorToken("auditor-1");
        assertEquals(200, call(HttpMethod.GET, STATEMENT, auditor).status());
        assertEquals("auditor-1", RECEIVED.poll().userId());

        assertEquals(403, call(HttpMethod.POST, "/api/v1/transactions", auditor).status());
        assertTrue(RECEIVED.isEmpty(), "the gateway blocks the write before it reaches a service");
    }

    @Test
    void theStatementIsRoutedForAnyLoggedInUserAndNeedsAToken() {
        assertEquals(200, call(HttpMethod.GET, STATEMENT, token("user-1", "USER")).status(),
                "the gateway lets any logged-in user through; account-service checks ownership");
        Upstream seen = RECEIVED.poll();
        assertEquals("GET", seen.method());
        assertEquals(STATEMENT, seen.path());

        assertEquals(401, call(HttpMethod.GET, STATEMENT, null).status());
        assertTrue(RECEIVED.isEmpty(), "the unauthenticated call did not reach the upstream");
    }

    // ------------------------------------------------------------------ helpers

    private Response call(HttpMethod method, String uri, String bearer, String... headers) {
        ResponseEntity<String> entity = client.method(method).uri(uri)
                .headers(h -> {
                    if (bearer != null) {
                        h.setBearerAuth(bearer);
                    }
                    for (int i = 0; i < headers.length; i += 2) {
                        h.set(headers[i], headers[i + 1]);
                    }
                })
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, res) -> { })
                .toEntity(String.class);
        return new Response(entity.getStatusCode().value(), entity.getBody(),
                entity.getHeaders().getFirst("X-Request-Id"));
    }

    static String token(String subject, String role) {
        return token(TestServiceKeys.LOGIN, subject, role);
    }

    private static String token(String privateKey, String subject, String role) {
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer("elibanking-auth")
                    .subject(subject)
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(600)))
                    .claim("role", role)
                    .claim("email", subject + "@example.test")
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), claims);
            jwt.sign(new ECDSASigner(ServiceKeys.privateKey("test key", privateKey)));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("could not sign a test token", e);
        }
    }

    private static String auditorToken(String subject) {
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer("elibanking-auth").subject(subject)
                    .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(600)))
                    .claim("role", "ADMIN").claim("roles", List.of("ROLE_AUDITOR"))
                    .claim("authorities", AdminRbac.permissionsFor("ROLE_AUDITOR").stream().sorted().toList())
                    .claim("email", subject + "@example.test").build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), claims);
            jwt.sign(new ECDSASigner(ServiceKeys.privateKey("test key", TestServiceKeys.LOGIN)));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("could not sign an auditor token", e);
        }
    }

    private static HttpServer startUpstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", AdminRoutesTest::record);
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void record(HttpExchange exchange) throws IOException {
        RECEIVED.add(new Upstream(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                exchange.getRequestURI().getRawQuery(), header(exchange, "Authorization"), header(exchange, "X-User-Id"),
                header(exchange, "X-User-Role"), header(exchange, "Idempotency-Key"), header(exchange, "X-Request-Id"),
                header(exchange, "verif-hash"), new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
        byte[] body = "{\"upstream\":true}".getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private static String header(HttpExchange exchange, String name) {
        return exchange.getRequestHeaders().getFirst(name);
    }
}
