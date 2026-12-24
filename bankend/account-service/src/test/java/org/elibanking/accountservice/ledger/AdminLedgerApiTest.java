package org.elibanking.accountservice.ledger;

import org.elibanking.accountservice.TestTokens;
import org.elibanking.accountservice.TestcontainersConfiguration;
import org.elibanking.common.money.Money;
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
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reconciliation, the statement and the admin adjustments, over HTTP with real tokens. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class AdminLedgerApiTest {

    private static final Pattern LINE_ID = Pattern.compile("\"lineId\":(\\d+)");
    private static final Pattern NEXT = Pattern.compile("\"nextAfterLineId\":(\\d+)");
    private static final Pattern BALANCE = Pattern.compile("\"balance\":\"([^\"]+)\"");
    private static final Pattern ENTRY_ID = Pattern.compile("\"entryId\":\\s*(\\d+)");

    private static long entryIdOf(String body) {
        Matcher m = ENTRY_ID.matcher(body);
        assertTrue(m.find(), "no entryId in " + body);
        return Long.parseLong(m.group(1));
    }

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    LedgerPostingService ledger;

    private RestClient client;

    @BeforeEach
    void setUp() {
        client = RestClient.create("http://localhost:" + port);
    }

    record Response(int status, String body) {
    }

    @Test
    void reconciliationIsForAdminsOnly() {
        assertEquals(401, send(HttpMethod.GET, "/api/v1/admin/ledger/reconciliation", null, null).status());
        assertEquals(403, send(HttpMethod.GET, "/api/v1/admin/ledger/reconciliation",
                TestTokens.userToken("user-1", "USER"), null).status());
        Response admin = send(HttpMethod.GET, "/api/v1/admin/ledger/reconciliation",
                TestTokens.userToken("admin-1", "ADMIN"), null);
        assertEquals(200, admin.status());
        assertTrue(admin.body().contains("\"clean\":true"), "the ledger is consistent: " + admin.body());
    }

    @Test
    void theStatementShowsRunningBalancesAndPagesByLine() {
        String owner = "owner-" + UUID.randomUUID();
        String account = wallet(owner, "0.00");
        post(account, "CREDIT", "10.00");
        post(account, "CREDIT", "20.00");
        post(account, "DEBIT", "5.00");
        String ownerToken = TestTokens.userToken(owner, "USER");

        Response first = send(HttpMethod.GET, "/api/v1/accounts/" + account + "/statement?size=2", ownerToken, null);
        assertEquals(200, first.status());
        assertTrue(first.body().contains("\"openingBalance\":\"0.00\""), first.body());
        assertTrue(first.body().contains("\"runningBalance\":\"10.00\""), first.body());
        assertTrue(first.body().contains("\"runningBalance\":\"30.00\""), first.body());
        Matcher next = NEXT.matcher(first.body());
        assertTrue(next.find(), "a full page has a cursor: " + first.body());
        long cursor = Long.parseLong(next.group(1));

        Response second = send(HttpMethod.GET,
                "/api/v1/accounts/" + account + "/statement?size=2&afterLineId=" + cursor, ownerToken, null);
        assertEquals(200, second.status());
        assertTrue(second.body().contains("\"openingBalance\":\"30.00\""), "the opening balance is the balance before the page");
        assertTrue(second.body().contains("\"runningBalance\":\"25.00\""), second.body());
        assertTrue(second.body().contains("\"nextAfterLineId\":null"), "the last page has no cursor: " + second.body());
    }

    @Test
    void theStatementIsForTheOwnerOrAnAdmin() {
        String owner = "owner-" + UUID.randomUUID();
        String account = wallet(owner, "0.00");
        post(account, "CREDIT", "10.00");

        assertEquals(403, send(HttpMethod.GET, "/api/v1/accounts/" + account + "/statement",
                TestTokens.userToken("someone-else", "USER"), null).status());
        assertEquals(200, send(HttpMethod.GET, "/api/v1/accounts/" + account + "/statement",
                TestTokens.userToken(owner, "USER"), null).status());
        assertEquals(200, send(HttpMethod.GET, "/api/v1/accounts/" + account + "/statement",
                TestTokens.userToken("admin-1", "ADMIN"), null).status());
        assertEquals(401, send(HttpMethod.GET, "/api/v1/accounts/" + account + "/statement", null, null).status());
    }

    @Test
    void aCreditMovesMoneyOnlyWhenAnotherAdminApprovesIt() {
        String account = wallet("owner-" + UUID.randomUUID(), "0.00");
        String key = "adj-" + UUID.randomUUID();

        Response asked = adjust(account, "credit", "50.00", "bonus", ADMIN_1, key);
        assertEquals(202, asked.status(), asked.body());
        assertTrue(asked.body().contains("\"status\":\"PENDING\""), asked.body());
        assertEquals("0.00", balance(account), "a request moves no money");
        long id = idOf(asked);
        assertTrue(send(HttpMethod.GET, "/api/v1/admin/adjustments?limit=200", ADMIN_2, null).body().contains("\"id\":" + id + ","));

        assertEquals(id, idOf(adjust(account, "credit", "50.00", "bonus", ADMIN_1, key)), "the same key gives the same request");
        assertEquals(422, adjust(account, "credit", "51.00", "bonus", ADMIN_1, key).status(), "the same key with a different amount");

        Response approved = decide(id, "approve", ADMIN_2);
        assertEquals(200, approved.status(), approved.body());
        assertTrue(approved.body().contains("\"status\":\"APPROVED\""), approved.body());
        assertEquals("50.00", balance(account));

        assertEquals(entryIdOf(approved.body()), entryIdOf(decide(id, "approve", ADMIN_2).body()), "a second click changes nothing");
        assertEquals(409, decide(id, "approve", ADMIN_3).status());
        assertEquals(409, decide(id, "reject?reason=late", ADMIN_3).status());
        assertEquals("50.00", balance(account), "the credit is applied once");

        assertEquals("admin-1", auditActor(account, "ADMIN_CREDIT_REQUESTED"));
        assertEquals("admin-2", auditActor(account, "ADMIN_CREDIT"));
        assertEquals(0L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM account_audit_log WHERE entity_type = 'JOURNAL_ENTRY' AND entity_id = ?",
                Long.class, String.valueOf(entryIdOf(approved.body()))), "no double audit rows");
        assertTrue(send(HttpMethod.GET, "/api/v1/admin/ledger/reconciliation", ADMIN_1, null).body().contains("\"clean\":true"));
    }

    @Test
    void nobodyApprovesTheirOwnRequestOrTheirOwnAccount() {
        String account = wallet("admin-2", "0.00");
        long id = idOf(adjust(account, "credit", "1000000.00", "gift", ADMIN_1, "adj-" + UUID.randomUUID()));

        assertEquals(403, decide(id, "approve", ADMIN_1).status(), "the requester");
        assertEquals(403, decide(id, "approve", ADMIN_2).status(), "the owner of the account");
        assertEquals("0.00", balance(account));
        assertEquals(200, decide(id, "approve", ADMIN_3).status());
        assertEquals("1000000.00", balance(account));
    }

    @Test
    void onlyASuperAdminCanAskListApproveOrReject() {
        String account = wallet("owner-" + UUID.randomUUID(), "0.00");
        long id = idOf(adjust(account, "credit", "5.00", "bonus", ADMIN_1, "adj-" + UUID.randomUUID()));
        for (String token : new String[]{TestTokens.userToken("user-1", "USER"), TestTokens.serviceToken()}) {
            assertEquals(403, adjust(account, "credit", "5.00", "x", token, "adj-" + UUID.randomUUID()).status());
            assertEquals(403, send(HttpMethod.GET, "/api/v1/admin/adjustments", token, null).status());
            assertEquals(403, decide(id, "approve", token).status());
            assertEquals(403, decide(id, "reject?reason=x", token).status());
        }
        assertEquals(401, decide(id, "approve", null).status());
        assertEquals("0.00", balance(account));
    }

    @Test
    void aRejectedOrOldRequestCannotBeApproved() {
        String account = wallet("owner-" + UUID.randomUUID(), "0.00");
        long rejected = idOf(adjust(account, "credit", "5.00", "typo", ADMIN_1, "adj-" + UUID.randomUUID()));
        assertEquals(400, decide(rejected, "reject?reason=", ADMIN_1).status(), "a reason is required");
        assertEquals(200, decide(rejected, "reject?reason=wrong+amount", ADMIN_1).status(), "the requester can take it back");
        assertEquals(409, decide(rejected, "approve", ADMIN_2).status());

        jdbc.update("""
                INSERT INTO admin_adjustment_request (direction, account_number, amount, currency, reason, idempotency_key, requested_by,
                                                      created_at, expires_at)
                VALUES ('CREDIT', ?, 5, 'NGN', 'old', ?, 'admin-1', UTC_TIMESTAMP(6) - INTERVAL 25 HOUR, UTC_TIMESTAMP(6) - INTERVAL 1 HOUR)
                """, account, "old-" + UUID.randomUUID());
        long old = jdbc.queryForObject("SELECT id FROM admin_adjustment_request WHERE account_number = ? AND reason = 'old'", Long.class, account);
        Response late = decide(old, "approve", ADMIN_2);
        assertEquals(409, late.status());
        assertTrue(late.body().contains("EXPIRED"), late.body());
        assertFalse(send(HttpMethod.GET, "/api/v1/admin/adjustments?limit=200", ADMIN_2, null).body().contains("\"id\":" + old + ","));
        assertTrue(send(HttpMethod.GET, "/api/v1/admin/adjustments?status=EXPIRED", ADMIN_2, null).body().contains("\"id\":" + old + ","));
        assertEquals("0.00", balance(account));
    }

    @Test
    void aDeductCannotTakeTheWalletBelowZeroAndStaysOpen() {
        String account = wallet("owner-" + UUID.randomUUID(), "50.00");
        long tooMuch = idOf(adjust(account, "deduct", "60.00", "fee", ADMIN_1, "adj-" + UUID.randomUUID()));
        assertEquals(422, decide(tooMuch, "approve", ADMIN_2).status());
        assertEquals("PENDING", jdbc.queryForObject("SELECT status FROM admin_adjustment_request WHERE id = ?", String.class, tooMuch));
        assertEquals(200, decide(idOf(adjust(account, "deduct", "20.00", "fee", ADMIN_1, "adj-" + UUID.randomUUID())), "approve", ADMIN_2).status());
        assertEquals("30.00", balance(account));
    }

    @Test
    void whenTwoAdminsApproveAtTheSameMomentTheMoneyMovesOnce() throws Exception {
        String account = wallet("owner-" + UUID.randomUUID(), "0.00");
        long id = idOf(adjust(account, "credit", "10.00", "race", ADMIN_1, "adj-" + UUID.randomUUID()));
        List<Callable<Integer>> clicks = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            String token = i % 2 == 0 ? ADMIN_2 : ADMIN_3;
            clicks.add(() -> decide(id, "approve", token).status());
        }
        try (ExecutorService pool = Executors.newFixedThreadPool(12)) {
            for (Future<Integer> click : pool.invokeAll(clicks)) {
                assertTrue(List.of(200, 409).contains(click.get()), "status " + click.get());
            }
        }
        assertEquals("10.00", balance(account));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM account_audit_log WHERE entity_id = ? AND action = 'ADMIN_CREDIT'", Long.class, account));
    }

    /** The rules hold in the database too, so a mistake in the code cannot skip them. */
    @Test
    void theDatabaseRefusesAOneAdminApprovalAndAChangedRequest() {
        String account = wallet("owner-" + UUID.randomUUID(), "0.00");
        long id = idOf(adjust(account, "credit", "5.00", "bonus", ADMIN_1, "adj-" + UUID.randomUUID()));
        String update = "UPDATE admin_adjustment_request SET ";
        for (String change : new String[]{"status = 'APPROVED', decided_by = 'admin-1', entry_id = 1", "status = 'APPROVED', entry_id = 1",
                "status = 'APPROVED', decided_by = 'admin-2'", "amount = 5000", "account_number = '1'", "requested_by = 'admin-9'",
                "expires_at = expires_at + INTERVAL 1 YEAR", "reason = 'Bonus'"}) {
            assertThrows(DataAccessException.class, () -> jdbc.update(update + change + " WHERE id = ?", id), change);
        }
        assertEquals(200, decide(id, "reject?reason=no", ADMIN_2).status());
        assertThrows(DataAccessException.class, () -> jdbc.update(update + "status = 'PENDING' WHERE id = ?", id), "a decision is final");
        assertThrows(DataAccessException.class, () -> jdbc.update("DELETE FROM admin_adjustment_request WHERE id = ?", id));
    }

    @Test
    void anAdjustmentNeedsAReasonAKeyAValidAmountAndAnAccount() {
        String account = wallet("owner-" + UUID.randomUUID(), "0.00");
        String key = "adj-" + UUID.randomUUID();
        assertEquals(400, adjust(account, "credit", "1.00", "", ADMIN_1, key).status(), "a reason is required");
        assertEquals(400, adjust(account, "credit", "1.00", "x".repeat(201), ADMIN_1, key).status(), "a long reason");
        assertEquals(400, adjust(account, "credit", "1.00", "x", ADMIN_1, null).status(), "an Idempotency-Key is required");
        assertEquals(400, adjust(account, "credit", "1.00", "x", ADMIN_1, "k".repeat(101)).status(), "a long key");
        assertEquals(400, adjust(account, "credit", "-1.00", "x", ADMIN_1, key).status());
        assertEquals(400, adjust(account, "credit", "0", "x", ADMIN_1, key).status());
        assertEquals(404, adjust("NO-SUCH-ACCOUNT", "credit", "1.00", "x", ADMIN_1, key).status());
        assertEquals(400, send(HttpMethod.PUT, "/api/v1/admin/accounts/" + account + "/credit", ADMIN_1, key).status(), "no amount");
        assertEquals(400, send(HttpMethod.GET, "/api/v1/admin/adjustments?status=nonsense", ADMIN_1, null).status());
        assertEquals(404, decide(999_999_999L, "approve", ADMIN_1).status());
        assertEquals(400, send(HttpMethod.POST, "/api/v1/admin/adjustments/abc/approve", ADMIN_1, null).status());
        assertEquals("0.00", balance(account));
    }

    // ------------------------------------------------------------------ helpers

    private static final String ADMIN_1 = TestTokens.userToken("admin-1", "ADMIN");
    private static final String ADMIN_2 = TestTokens.userToken("admin-2", "ADMIN");
    private static final String ADMIN_3 = TestTokens.userToken("admin-3", "ADMIN");
    private static final Pattern REQUEST_ID = Pattern.compile("\"id\":(\\d+)");

    private Response adjust(String account, String direction, String amount, String reason, String token, String key) {
        return send(HttpMethod.PUT, "/api/v1/admin/accounts/" + account + "/" + direction + "?amount=" + amount + "&reason=" + reason, token, key);
    }

    private Response decide(long id, String decision, String token) {
        return send(HttpMethod.POST, "/api/v1/admin/adjustments/" + id + "/" + decision, token, null);
    }

    private static long idOf(Response response) {
        Matcher m = REQUEST_ID.matcher(response.body());
        assertTrue(m.find(), "no id in " + response.body());
        return Long.parseLong(m.group(1));
    }

    private String auditActor(String account, String action) {
        return jdbc.queryForObject("SELECT actor FROM account_audit_log WHERE entity_id = ? AND action = ?", String.class, account, action);
    }

    private Response send(HttpMethod method, String uri, String bearer, String idempotencyKey) {
        ResponseEntity<String> entity = client.method(method).uri(uri)
                .headers(h -> {
                    if (bearer != null) {
                        h.setBearerAuth(bearer);
                    }
                    if (idempotencyKey != null) {
                        h.set("Idempotency-Key", idempotencyKey);
                    }
                })
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, res) -> { })
                .toEntity(String.class);
        return new Response(entity.getStatusCode().value(), entity.getBody());
    }

    private String balance(String accountNumber) {
        Response response = send(HttpMethod.GET, "/internal/v1/ledger/accounts/" + accountNumber,
                TestTokens.serviceToken(), null);
        Matcher m = BALANCE.matcher(response.body());
        assertTrue(m.find(), "no balance: " + response.body());
        return m.group(1);
    }

    private void post(String accountNumber, String side, String amount) {
        long wallet = jdbc.queryForObject("SELECT ledger_account_id FROM accounts WHERE account_number = ?",
                Long.class, accountNumber);
        long equity = jdbc.queryForObject(
                "SELECT id FROM ledger_account WHERE code = 'OPENING_BALANCE_EQUITY:NGN'", Long.class);
        Money money = Money.of(amount, "NGN");
        Side walletSide = Side.valueOf(side);
        ledger.post(PostingRequest.of("TEST", "stmt-" + UUID.randomUUID(), List.of(
                new PostingLine(wallet, walletSide, money),
                new PostingLine(equity, walletSide.opposite(), money))));
    }

    /** A customer wallet with an accounts row owned by {@code ownerId}, funded through the ledger. */
    private String wallet(String ownerId, String balance) {
        String ownerRef = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO ledger_account (owner_type, owner_ref, type, currency) VALUES ('USER', ?, 'LIABILITY', 'NGN')",
                ownerRef);
        long wallet = jdbc.queryForObject("SELECT id FROM ledger_account WHERE owner_ref = ?", Long.class, ownerRef);
        String accountNumber = String.format("%010d", ThreadLocalRandom.current().nextLong(1_000_000_000L));
        String phone = "084" + String.format("%08d", ThreadLocalRandom.current().nextLong(100_000_000L));
        jdbc.update("""
                INSERT INTO accounts (id, account_holder_name, account_number, account_status, account_type, balance,
                                      created_at, daily_transaction_limit, email, phone, updated_at, currency,
                                      ledger_account_id, owner_id)
                VALUES (?, 'Statement Test', ?, 'ACTIVE', 'SAVINGS', 0.00, NOW(6), 100000.00, ?, ?, NOW(6), 'NGN', ?, ?)
                """, UUID.randomUUID().toString(), accountNumber, ownerRef + "@example.test", phone, wallet, ownerId);
        if (new java.math.BigDecimal(balance).signum() > 0) {
            long equity = jdbc.queryForObject(
                    "SELECT id FROM ledger_account WHERE code = 'OPENING_BALANCE_EQUITY:NGN'", Long.class);
            ledger.post(PostingRequest.of("FUNDING", "fund-" + UUID.randomUUID(), List.of(
                    new PostingLine(equity, Side.DEBIT, Money.of(balance, "NGN")),
                    new PostingLine(wallet, Side.CREDIT, Money.of(balance, "NGN")))));
        }
        return accountNumber;
    }
}
