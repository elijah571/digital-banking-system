package org.elibanking.accountservice.service;

import org.elibanking.accountservice.TestTokens;
import org.elibanking.accountservice.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A blocked account opens again only with two members of staff, over HTTP with real tokens. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class AccountUnblockTest {

    private static final String PATH = "/api/v1/accounts/unblock-requests";
    private static final Pattern ID = Pattern.compile("\"id\":(\\d+)");
    private static final String STAFF_1 = TestTokens.userToken("staff-1", "ADMIN");
    private static final String STAFF_2 = TestTokens.userToken("staff-2", "ADMIN");

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    AccountService accounts;

    private RestClient client;

    @BeforeEach
    void setUp() {
        client = RestClient.create("http://localhost:" + port);
    }

    record Response(int status, String body) {
    }

    @Test
    void aSecondPersonOpensTheAccountAgain() {
        String account = blockedAccount("owner-1");

        Response asked = ask(account, STAFF_1);
        assertEquals(202, asked.status(), asked.body());
        assertEquals("BLOCKED", statusOf(account), "asking changes nothing");
        assertTrue(asked.body().contains("\"requestedByEmail\":\"staff-1@example.test\""), "the second person sees who asks: " + asked.body());
        assertEquals(409, ask(account, STAFF_2).status(), "only one request may wait");
        assertTrue(send(HttpMethod.GET, PATH + "?limit=200", STAFF_2).body().contains("\"id\":" + id(asked) + ","));

        assertEquals(403, decide(asked, "approve", STAFF_1).status(), "the requester cannot approve");
        assertEquals("BLOCKED", statusOf(account));

        Response approved = decide(asked, "approve", STAFF_2);
        assertEquals(200, approved.status(), approved.body());
        assertTrue(approved.body().contains("\"status\":\"APPROVED\""), approved.body());
        assertEquals("ACTIVE", statusOf(account));
        assertEquals(200, decide(asked, "approve", STAFF_2).status(), "the same click again");
        assertEquals(409, decide(asked, "reject?reason=late", STAFF_1).status(), "a decision is final");
        assertEquals(List.of("ACCOUNT_BLOCKED", "ACCOUNT_UNBLOCK_REQUESTED", "ACCOUNT_UNBLOCKED"), auditOf(account));
    }

    @Test
    void nobodyOpensTheirOwnAccount() {
        String account = blockedAccount("staff-2");

        assertEquals(403, ask(account, STAFF_2).status());
        assertEquals(403, decide(ask(account, STAFF_1), "approve", STAFF_2).status());
        assertEquals("BLOCKED", statusOf(account));
    }

    @Test
    void customersAndAuditorsAreRefused() {
        String account = blockedAccount("owner-1");
        Response asked = ask(account, STAFF_1);
        for (String token : List.of(TestTokens.userToken("owner-1", "USER"), TestTokens.auditorToken("auditor-1"))) {
            assertEquals(403, ask(account, token).status());
            assertEquals(403, send(HttpMethod.GET, PATH, token).status());
            assertEquals(403, decide(asked, "approve", token).status());
            assertEquals(403, decide(asked, "reject?reason=x", token).status());
        }
        assertEquals(401, send(HttpMethod.GET, PATH, null).status());
        assertEquals("BLOCKED", statusOf(account));
    }

    @Test
    void wrongRequestsAreRefused() {
        String active = account("owner-1", "ACTIVE");
        assertEquals(409, ask(active, STAFF_1).status(), "it is not blocked");
        assertEquals(409, ask(account("owner-1", "CLOSED"), STAFF_1).status(), "a closed account stays closed");
        assertEquals(404, ask("0000000000", STAFF_1).status());
        assertEquals(400, send(HttpMethod.POST, PATH + "?accountNumber=" + active + "&reason=%20", STAFF_1).status());
        assertEquals(400, send(HttpMethod.GET, PATH + "?status=OTHER", STAFF_1).status());
        assertEquals(404, send(HttpMethod.POST, PATH + "/999999999/approve", STAFF_1).status());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM account_unblock_request WHERE account_number = ?", Integer.class, active));
    }

    @Test
    void aRejectedRequestLeavesTheAccountBlockedAndANewOneMayFollow() {
        String account = blockedAccount("owner-1");
        Response first = ask(account, STAFF_1);
        assertEquals(400, send(HttpMethod.POST, PATH + "/" + id(first) + "/reject?reason=", STAFF_2).status());
        assertEquals(200, decide(first, "reject?reason=not+sure", STAFF_2).status());
        assertEquals("BLOCKED", statusOf(account));
        assertEquals(200, decide(ask(account, STAFF_1), "approve", STAFF_2).status());
        assertEquals("ACTIVE", statusOf(account));
    }

    /** The request was made before the new alarm, so nobody may approve it any more. */
    @Test
    void aNewBlockEndsAWaitingRequest() {
        String account = blockedAccount("owner-1");
        Response asked = ask(account, STAFF_1);

        accounts.blockAccount(account);

        assertEquals(409, decide(asked, "approve", STAFF_2).status());
        assertEquals("BLOCKED", statusOf(account));
        assertEquals(202, ask(account, STAFF_1).status(), "staff may ask again");
    }

    @Test
    void anOldRequestExpires() {
        String account = blockedAccount("owner-1");
        jdbc.update("INSERT INTO account_unblock_request (account_number, reason, requested_by, created_at, expires_at)"
                + " VALUES (?, 'old', 'staff-1', UTC_TIMESTAMP(6) - INTERVAL 2 DAY, UTC_TIMESTAMP(6) - INTERVAL 1 DAY)", account);
        long old = jdbc.queryForObject("SELECT MAX(id) FROM account_unblock_request WHERE account_number = ?", Long.class, account);

        assertEquals(409, send(HttpMethod.POST, PATH + "/" + old + "/approve", STAFF_2).status());
        assertTrue(send(HttpMethod.GET, PATH + "?status=EXPIRED&limit=200", STAFF_2).body().contains("\"id\":" + old + ","));
        assertEquals(202, ask(account, STAFF_1).status(), "an expired request does not stand in the way");
        assertEquals("BLOCKED", statusOf(account));
    }

    @Test
    void theDatabaseRefusesOnePersonAndChangedRequests() {
        long id = id(ask(blockedAccount("owner-1"), STAFF_1));
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "UPDATE account_unblock_request SET status = 'APPROVED', decided_by = 'staff-1' WHERE id = ?", id));
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "UPDATE account_unblock_request SET account_number = 'other' WHERE id = ?", id));
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "UPDATE account_unblock_request SET requested_by_email = 'other' WHERE id = ?", id));
        assertThrows(DataAccessException.class, () -> jdbc.update("DELETE FROM account_unblock_request WHERE id = ?", id));
    }

    @Test
    void approvalsAndANewBlockAtTheSameTimeNeverDeadlock() throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            for (int round = 0; round < 60; round++) {
                String account = blockedAccount("owner-1");
                Response asked = ask(account, STAFF_1);
                List<Future<Integer>> approvals = new ArrayList<>();
                approvals.add(pool.submit(() -> decide(asked, "approve", STAFF_2).status()));
                approvals.add(pool.submit(() -> decide(asked, "approve", TestTokens.userToken("staff-3", "ADMIN")).status()));
                Future<?> block = pool.submit(() -> accounts.blockAccount(account));
                block.get(20, TimeUnit.SECONDS);
                int opened = 0;
                for (Future<Integer> approval : approvals) {
                    int status = approval.get(20, TimeUnit.SECONDS);
                    assertTrue(status == 200 || status == 409, "status " + status);
                    opened += status == 200 ? 1 : 0;
                }
                assertTrue(opened <= 1, "two people cannot both approve");
                assertEquals("BLOCKED", statusOf(account), "the newest alarm wins, or it came first and ended the request");
            }
        }
    }

    @Test
    void aCustomerFreezesOnlyTheirOwnAccountsAndNeedsTwoStaffToOpenThem() {
        String owner = "owner-" + UUID.randomUUID();
        String mine = account(owner, "ACTIVE");
        String other = account("owner-" + UUID.randomUUID(), "ACTIVE");
        String me = TestTokens.userToken(owner, "USER");
        String freeze = "/api/v1/accounts/me/freeze";

        assertEquals(401, send(HttpMethod.POST, freeze, null).status());
        Response frozen = send(HttpMethod.POST, freeze, me);
        assertEquals(200, frozen.status(), frozen.body());
        assertTrue(frozen.body().contains(mine));
        assertEquals(200, send(HttpMethod.POST, freeze, me).status(), "a second click is safe");
        assertEquals("BLOCKED", statusOf(mine));
        assertEquals("ACTIVE", statusOf(other));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM account_audit_log WHERE entity_id = ? AND actor = ?"
                + " AND action = 'ACCOUNT_FROZEN_BY_CUSTOMER'", Integer.class, mine, owner));
        assertEquals(403, send(HttpMethod.POST, PATH + "?accountNumber=" + mine + "&reason=mine", me).status(), "a customer cannot ask to unblock");

        assertEquals(200, decide(ask(mine, STAFF_1), "approve", STAFF_2).status());
        assertEquals("ACTIVE", statusOf(mine));
        assertEquals(404, send(HttpMethod.POST, freeze, TestTokens.userToken("nobody-" + UUID.randomUUID(), "USER")).status());
    }

    /** Requests for different accounts share an index. They must not lock each other's place in it. */
    @Test
    void manyAccountsAtTheSameTimeNeverDeadlock() throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 80; i++) {
                String account = blockedAccount("owner-1");
                results.add(pool.submit(() -> {
                    Response asked = ask(account, STAFF_1);
                    if (asked.status() != 202) return asked.status();
                    accounts.blockAccount(account);
                    Response again = ask(account, STAFF_1);
                    return again.status() == 202 ? decide(again, "approve", STAFF_2).status() : again.status();
                }));
            }
            for (Future<Integer> result : results) assertEquals(200, result.get(30, TimeUnit.SECONDS));
        }
    }

    /** Blocking used to save the whole row, and so it wrote an old balance over money that arrived at the same time. */
    @Test
    void blockingNeverTouchesABalanceThatIsChanging() throws Exception {
        String account = account("owner-1", "ACTIVE");
        CompletableFuture<Void> block = tx.execute(status -> {
            jdbc.update("UPDATE accounts SET balance = 500.00 WHERE account_number = ?", account);
            CompletableFuture<Void> running = CompletableFuture.runAsync(() -> accounts.blockAccount(account));
            sleep();   // the block has started, and it waits for this row
            return running;
        });
        block.get(20, TimeUnit.SECONDS);

        assertEquals("BLOCKED", statusOf(account));
        assertEquals(new BigDecimal("500.00"), jdbc.queryForObject("SELECT balance FROM accounts WHERE account_number = ?", BigDecimal.class, account));
    }

    private static void sleep() {
        try {
            Thread.sleep(1500);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private Response ask(String account, String token) {
        return send(HttpMethod.POST, PATH + "?accountNumber=" + account + "&reason=customer+called", token);
    }

    private Response decide(Response asked, String decision, String token) {
        return send(HttpMethod.POST, PATH + "/" + id(asked) + "/" + decision, token);
    }

    private static long id(Response response) {
        Matcher m = ID.matcher(response.body());
        assertTrue(m.find(), response.status() + " " + response.body());
        return Long.parseLong(m.group(1));
    }

    private Response send(HttpMethod method, String uri, String token) {
        ResponseEntity<String> entity = client.method(method).uri(java.net.URI.create("http://localhost:" + port + uri))
                .headers(h -> {
                    if (token != null) {
                        h.setBearerAuth(token);
                    }
                })
                .retrieve().onStatus(HttpStatusCode::isError, (req, res) -> { }).toEntity(String.class);
        return new Response(entity.getStatusCode().value(), entity.getBody());
    }

    private String statusOf(String account) {
        return jdbc.queryForObject("SELECT account_status FROM accounts WHERE account_number = ?", String.class, account);
    }

    private List<String> auditOf(String account) {
        return jdbc.queryForList("SELECT action FROM account_audit_log WHERE entity_id = ? ORDER BY id", String.class, account);
    }

    private String blockedAccount(String owner) {
        String account = account(owner, "ACTIVE");
        accounts.blockAccount(account);
        return account;
    }

    private String account(String owner, String status) {
        String ref = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO ledger_account (owner_type, owner_ref, type, currency) VALUES ('USER', ?, 'LIABILITY', 'NGN')", ref);
        long wallet = jdbc.queryForObject("SELECT id FROM ledger_account WHERE owner_ref = ?", Long.class, ref);
        String number = String.format("%010d", ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L));
        String phone = "083" + String.format("%08d", ThreadLocalRandom.current().nextLong(100_000_000L));
        jdbc.update("""
                INSERT INTO accounts (id, account_holder_name, account_number, account_status, account_type, balance, created_at,
                                      daily_transaction_limit, email, phone, updated_at, currency, ledger_account_id, owner_id)
                VALUES (?, 'Unblock Test', ?, ?, 'SAVINGS', 0.00, NOW(6), 100000.00, ?, ?, NOW(6), 'NGN', ?, ?)
                """, ref, number, status, ref + "@example.test", phone, wallet, owner);
        return number;
    }
}
