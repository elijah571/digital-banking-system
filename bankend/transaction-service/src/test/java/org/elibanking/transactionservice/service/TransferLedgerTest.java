package org.elibanking.transactionservice.service;

import org.elibanking.common.testsupport.TestServiceKeys;
import feign.FeignException;
import feign.Request;
import feign.Response;
import org.elibanking.transactionservice.TestcontainersConfiguration;
import org.elibanking.transactionservice.client.AccountInfo;
import org.elibanking.transactionservice.client.AccountService;
import org.elibanking.transactionservice.client.LedgerClient;
import org.elibanking.transactionservice.client.LedgerClient.LedgerEntryRequest;
import org.elibanking.transactionservice.client.LedgerClient.LedgerLine;
import org.elibanking.transactionservice.dto.TransactionRequest;
import org.elibanking.transactionservice.entity.Transaction;
import org.elibanking.transactionservice.entity.TransactionStatus;
import org.elibanking.transactionservice.entity.TransactionType;
import org.elibanking.transactionservice.exception.InvalidOtpException;
import org.elibanking.transactionservice.exception.TransactionRejectedException;
import org.elibanking.transactionservice.repository.TransactionRepository;
import org.elibanking.transactionservice.security.Caller;
import org.elibanking.transactionservice.security.UserTokens;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The transfer saga on the ledger (wallet-plan 3.4, slice 3c.3): hold, settle and release, with the keys from section 3.4. The
 * account-service ledger is mocked here; its own behaviour (locks, idempotency, funds) is tested in account-service.
 */
@SpringBootTest(properties = {"transfer.pin-required=false", "internal-auth.private-key=" + TestServiceKeys.TRANSACTION,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS, "otp.hmac-key=transaction-service-test-otp-hmac-key-0123456789",
        "auth.jwt-secret=" + UserTokens.SECRET, "outbox.relay.enabled=false", "transfer.recovery.enabled=false"})
@Import(TestcontainersConfiguration.class)
class TransferLedgerTest {

    @Autowired
    TransactionalService transfers;

    @Autowired
    TransactionRepository transactions;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    MySQLContainer mysqlContainer;

    @Autowired
    RedisTemplate<String, String> redis;

    @Autowired
    OtpCodes otps;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    AccountService accountService;

    @MockitoBean
    LedgerClient ledger;

    @Test
    void aTransferHoldsTheSenderAndSettlesToTheReceiver() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver, "ACTIVE");
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));

        String id = transfers.transfer(request(sender, receiver, "100.00"), new Caller(null, null, null)).getId();

        ArgumentCaptor<LedgerEntryRequest> posted = ArgumentCaptor.forClass(LedgerEntryRequest.class);
        verify(ledger).post(posted.capture());
        LedgerEntryRequest hold = posted.getValue();
        assertEquals("tx-" + id + "-hold", hold.idempotencyKey());
        assertLine(hold.lines().get(0), sender, null, "DEBIT", "100.00");
        assertLine(hold.lines().get(1), null, "TRANSFER_IN_FLIGHT:NGN", "CREDIT", "100.00");

        transfers.processCleanResult(id);

        // A fresh captor: the first one already holds the hold, and a reused captor would collect it again.
        ArgumentCaptor<LedgerEntryRequest> both = ArgumentCaptor.forClass(LedgerEntryRequest.class);
        verify(ledger, times(2)).post(both.capture());
        LedgerEntryRequest settle = both.getAllValues().get(1);
        assertEquals("tx-" + id + "-final", settle.idempotencyKey());
        assertLine(settle.lines().get(0), null, "TRANSFER_IN_FLIGHT:NGN", "DEBIT", "100.00");
        assertLine(settle.lines().get(1), receiver, null, "CREDIT", "100.00");
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(id).orElseThrow().getStatus());
    }

    @Test
    void statusAuditRowsAndEventsAreStoredWithTheirTransactionState() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver, "ACTIVE");
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));

        String id = transfers.transfer(request(sender, receiver, "100.00"), new Caller(null, null, null)).getId();
        transfers.processCleanResult(id);

        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM transaction_audit_log WHERE entity_id = ? " +
                "AND action = 'TRANSACTION_STATUS_CHANGED'", Integer.class, id));
        assertEquals(java.util.List.of("null->PROCESSING", "PROCESSING->SETTLING", "SETTLING->COMPLETED"),
                jdbc.query("SELECT CONCAT(COALESCE(JSON_UNQUOTE(JSON_EXTRACT(details, '$.from')), 'null'), '->', " +
                                "JSON_UNQUOTE(JSON_EXTRACT(details, '$.to'))) FROM transaction_audit_log " +
                                "WHERE entity_id = ? AND action = 'TRANSACTION_STATUS_CHANGED' ORDER BY id",
                        (rs, rowNum) -> rs.getString(1), id));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM transaction_outbox WHERE aggregate_id = ? " +
                "AND topic IN ('transaction.initiated', 'transaction.completed')", Integer.class, id));
        assertEquals("COMPLETED", transactions.findById(id).orElseThrow().getStatus().name());
    }

    @Test
    void anInsufficientBalanceFailsTheTransferAndTheRowSaysWhy() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver, "ACTIVE");
        when(ledger.post(any())).thenThrow(FeignException.errorStatus("LedgerClient#post",
                failure(422, "{\"detail\":\"Insufficient funds for account " + sender + "\"}")));

        assertThrows(FeignException.class, () -> transfers.transfer(request(sender, receiver, "100.00"), new Caller(null, null, null)));

        Transaction row = transactions.findBySenderAccountNumberOrderByCreatedAtDesc(sender).get(0);
        assertEquals(TransactionStatus.FAILED, row.getStatus());
        assertTrue(row.getFailureReason().contains("422"), row.getFailureReason());
        verify(ledger, times(1)).post(any());
    }

    @Test
    void aBlockedAccountIsRejectedBeforeAnyMoneyMoves() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver, "BLOCKED");

        assertThrows(TransactionRejectedException.class,
                () -> transfers.transfer(request(sender, receiver, "100.00"), new Caller(null, null, null)));

        verify(ledger, never()).post(any());
        assertTrue(transactions.findBySenderAccountNumberOrderByCreatedAtDesc(sender).isEmpty(),
                "no row is written for a refused transfer");
    }

    @Test
    void aCompletedTransferIsNotSettledAgain() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver, "ACTIVE");
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        String id = transfers.transfer(request(sender, receiver, "100.00"), new Caller(null, null, null)).getId();

        transfers.processCleanResult(id);
        transfers.processCleanResult(id);

        verify(ledger, times(2)).post(any());   // the hold, and one settle
    }

    @Test
    void aWrongOtpReleasesTheHoldBackToTheSenderWithItsOwnKey() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver, "ACTIVE");
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        String id = transfers.transfer(request(sender, receiver, "250.00"), new Caller(null, null, null)).getId();
        Transaction row = transactions.findById(id).orElseThrow();
        row.setStatus(TransactionStatus.PENDING_VERIFICATION);
        transactions.saveAndFlush(row);
        armOtp(id, "123456");

        wrongOtpUntilFlagged(id);

        ArgumentCaptor<LedgerEntryRequest> posted = ArgumentCaptor.forClass(LedgerEntryRequest.class);
        verify(ledger, times(2)).post(posted.capture());
        LedgerEntryRequest release = posted.getAllValues().get(1);
        assertEquals("tx-" + id + "-final", release.idempotencyKey());
        assertLine(release.lines().get(0), null, "TRANSFER_IN_FLIGHT:NGN", "DEBIT", "250.00");
        assertLine(release.lines().get(1), sender, null, "CREDIT", "250.00");
        assertEquals(TransactionStatus.FLAGGED, transactions.findById(id).orElseThrow().getStatus());
    }

    @Test
    void theReleaseIsPostedEvenWhenTheFraudEventHasAlreadyBlockedTheSender() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver, "ACTIVE");
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        String id = transfers.transfer(request(sender, receiver, "250.00"), new Caller(null, null, null)).getId();
        Transaction row = transactions.findById(id).orElseThrow();
        row.setStatus(TransactionStatus.PENDING_VERIFICATION);
        transactions.saveAndFlush(row);
        armOtp(id, "123456");
        // The wrong OTP publishes fraud.detected, and account-service blocks the sender. The refund runs after that.
        stubAccounts(sender, receiver, "BLOCKED");

        wrongOtpUntilFlagged(id);

        ArgumentCaptor<LedgerEntryRequest> posted = ArgumentCaptor.forClass(LedgerEntryRequest.class);
        verify(ledger, times(2)).post(posted.capture());
        LedgerEntryRequest release = posted.getAllValues().get(1);
        assertEquals("tx-" + id + "-final", release.idempotencyKey(), "a blocked sender still gets the refund");
        assertLine(release.lines().get(1), sender, null, "CREDIT", "250.00");
        assertEquals(TransactionStatus.FLAGGED, transactions.findById(id).orElseThrow().getStatus());
    }

    @Test
    void cleanAndVerificationRaceHasOneDatabaseOutcomeForFiftyTransfers() throws Exception {
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        for (int round = 0; round < 50; round++) {
            String sender = randomAccount();
            String receiver = randomAccount();
            stubAccounts(sender, receiver, "ACTIVE");
            String id = transfers.transfer(request(sender, receiver, "10.00"), new Caller(null, null, null)).getId();
            org.mockito.Mockito.clearInvocations(ledger);

            java.util.List<Object> results = Concurrently.together(
                    () -> { transfers.processCleanResult(id); return null; },
                    () -> transfers.claimPendingVerification(id));
            boolean verificationWon = Boolean.TRUE.equals(results.get(1));

            TransactionStatus finalStatus = transactions.findById(id).orElseThrow().getStatus();
            assertEquals(verificationWon ? TransactionStatus.PENDING_VERIFICATION : TransactionStatus.COMPLETED, finalStatus);
            ArgumentCaptor<LedgerEntryRequest> posts = ArgumentCaptor.forClass(LedgerEntryRequest.class);
            verify(ledger, times(verificationWon ? 0 : 1)).post(posts.capture());
            if (!verificationWon) {
                assertEquals("tx-" + id + "-final", posts.getValue().idempotencyKey());
            }
        }
    }

    @Test
    void cleanThatReadProcessingCannotSettleAfterVerificationClaimCommits() throws Exception {
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver, "ACTIVE");
        String id = transfers.transfer(request(sender, receiver, "11.00"), new Caller(null, null, null)).getId();
        CountDownLatch verificationClaimed = new CountDownLatch(1);
        CountDownLatch releaseVerification = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicLong cleanConnectionId = new java.util.concurrent.atomic.AtomicLong(-1);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var verification = executor.submit(() -> tx.executeWithoutResult(status -> {
                assertTrue(transfers.claimPendingVerification(id));
                verificationClaimed.countDown();
                try {
                    if (!releaseVerification.await(10, TimeUnit.SECONDS)) throw new AssertionError("verification transaction was not released");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }));
            assertTrue(verificationClaimed.await(10, TimeUnit.SECONDS), "verification claim acquired its row lock");
            var clean = executor.submit(() -> tx.executeWithoutResult(status -> {
                cleanConnectionId.set(jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class));
                transfers.processCleanResult(id);
            }));

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            boolean waiting = false;
            try (var root = DriverManager.getConnection(mysqlContainer.getJdbcUrl(), "root", mysqlContainer.getPassword());
                 var statement = root.prepareStatement("SELECT COUNT(*) FROM performance_schema.data_lock_waits w " +
                         "JOIN performance_schema.threads t ON t.THREAD_ID = w.REQUESTING_THREAD_ID " +
                         "WHERE t.PROCESSLIST_ID = ?")) {
                while (System.nanoTime() < deadline) {
                    long connectionId = cleanConnectionId.get();
                    if (connectionId > 0) {
                        statement.setLong(1, connectionId);
                        try (var result = statement.executeQuery()) {
                            result.next();
                            if (result.getLong(1) > 0) {
                                waiting = true;
                                break;
                            }
                        }
                    }
                    Thread.yield();
                }
            }
            assertTrue(waiting, "clean claim UPDATE should wait on the verification row lock");
            releaseVerification.countDown();
            verification.get(10, TimeUnit.SECONDS);
            clean.get(10, TimeUnit.SECONDS);
        } finally {
            releaseVerification.countDown();
            executor.shutdownNow();
        }

        assertEquals(TransactionStatus.PENDING_VERIFICATION, transactions.findById(id).orElseThrow().getStatus());
        verify(ledger, times(1)).post(any()); // transfer hold only; no settle post
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM transaction_outbox WHERE aggregate_id=? AND topic='transaction.completed'", Long.class, id));
    }

    @Test
    void completionPersistsItsTimestampAndOtpReturnsReloadedCompletedState() {
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver, "ACTIVE");
        String id = transfers.transfer(request(sender, receiver, "25.00"), new Caller(null, null, null)).getId();
        assertTrue(transfers.claimPendingVerification(id));
        armOtp(id, "123456");

        var response = transfers.verifyOTP(id, "123456", new Caller(null, null, null));

        assertEquals(TransactionStatus.COMPLETED, response.getStatus());
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(id).orElseThrow().getStatus());
        assertTrue(transactions.findById(id).orElseThrow().getCompletedAt() != null);
    }

    @Test
    void refundPersistsFailureReasonWithItsFinalStatus() {
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver, "ACTIVE");
        String id = transfers.transfer(request(sender, receiver, "15.00"), new Caller(null, null, null)).getId();
        assertTrue(transfers.claimPendingVerification(id));
        armOtp(id, "123456");

        wrongOtpUntilFlagged(id);

        Transaction refunded = transactions.findById(id).orElseThrow();
        assertEquals(TransactionStatus.FLAGGED, refunded.getStatus());
        assertTrue(refunded.getFailureReason().contains("Wrong OTP entered"));
    }

    @Test
    void oldSettlementClaimIsFinishedByRecoveryAndWritesItsOutboxEventOnce() {
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver, "ACTIVE");
        String id = transfers.transfer(request(sender, receiver, "30.00"), new Caller(null, null, null)).getId();
        jdbc.update("UPDATE transactions SET status='SETTLING', final_status='COMPLETED', final_claimed_at=? WHERE id=?",
                java.time.LocalDateTime.now().minusMinutes(2), id);

        transfers.recoverFinalizationClaims();
        transfers.recoverFinalizationClaims();

        assertEquals(TransactionStatus.COMPLETED, transactions.findById(id).orElseThrow().getStatus());
        assertTrue(transactions.findById(id).orElseThrow().getCompletedAt() != null);
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM transaction_outbox WHERE aggregate_id=? AND topic='transaction.completed'", Long.class, id));
    }

    @Test
    void cleanResultForUnheldProcessingTransferThrowsForKafkaRetry() {
        String id = unheldProcessingTransfer();
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> transfers.processCleanResult(id));
    }

    private String unheldProcessingTransfer() {
        Transaction transaction = new Transaction();
        transaction.setSenderAccountNumber(randomAccount());
        transaction.setSenderUserId("unheld-user");
        transaction.setReceiverAccountNumber(randomAccount());
        transaction.setReferenceNumber(java.util.UUID.randomUUID().toString());
        transaction.setType(TransactionType.TRANSFER);
        transaction.setStatus(TransactionStatus.PROCESSING);
        transaction.setAmount(new BigDecimal("10.00"));
        return transactions.saveAndFlush(transaction).getId();
    }

    @Test
    void recoveryAfterLedgerPostRetriesTheSameFinalKeyAndWritesOneEvent() {
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver, "ACTIVE");
        String id = transfers.transfer(request(sender, receiver, "31.00"), new Caller(null, null, null)).getId();
        jdbc.update("UPDATE transactions SET status='SETTLING', final_status='COMPLETED', final_claimed_at=? WHERE id=?",
                java.time.LocalDateTime.now().minusMinutes(2), id);
        LedgerEntryRequest alreadyPosted = new LedgerEntryRequest("TRANSFER_SETTLE", "tx-" + id + "-final", id,
                "tx-" + id, "transaction-service", java.util.List.of(
                new LedgerLine(null, "TRANSFER_IN_FLIGHT:NGN", "DEBIT", "31.00", "NGN"),
                new LedgerLine(receiver, null, "CREDIT", "31.00", "NGN")));
        ledger.post(alreadyPosted); // simulate the ledger commit before the service crashed
        org.mockito.Mockito.clearInvocations(ledger);

        transfers.recoverFinalizationClaims();

        ArgumentCaptor<LedgerEntryRequest> retry = ArgumentCaptor.forClass(LedgerEntryRequest.class);
        verify(ledger).post(retry.capture());
        assertEquals(alreadyPosted.idempotencyKey(), retry.getValue().idempotencyKey());
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(id).orElseThrow().getStatus());
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM transaction_outbox WHERE aggregate_id=? AND topic='transaction.completed'", Long.class, id));
    }

    @Test
    void oldExpiredRefundClaimIsFinishedByRecovery() {
        assertRefundClaimRecovery(TransactionStatus.EXPIRED, "transaction.refunded", false);
    }

    @Test
    void oldFlaggedRefundClaimIsFinishedByRecovery() {
        assertRefundClaimRecovery(TransactionStatus.FLAGGED, "transaction.refunded", true);
    }

    private void assertRefundClaimRecovery(TransactionStatus outcome, String topic, boolean fraudEvent) {
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver, "ACTIVE");
        String id = transfers.transfer(request(sender, receiver, "32.00"), new Caller(null, null, null)).getId();
        jdbc.update("UPDATE transactions SET status='REFUNDING', final_status=?, final_reason='recovery test', final_claimed_at=? WHERE id=?",
                outcome.name(), java.time.LocalDateTime.now().minusMinutes(2), id);

        transfers.recoverFinalizationClaims();

        Transaction row = transactions.findById(id).orElseThrow();
        assertEquals(outcome, row.getStatus());
        assertTrue(row.getFailureReason().contains("recovery test"));
        ArgumentCaptor<LedgerEntryRequest> posted = ArgumentCaptor.forClass(LedgerEntryRequest.class);
        verify(ledger, times(2)).post(posted.capture()); // original hold plus one final release
        assertEquals("tx-" + id + "-final", posted.getAllValues().get(1).idempotencyKey());
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM transaction_outbox WHERE aggregate_id=? AND topic=?", Long.class, id, topic));
        assertEquals(fraudEvent ? 1L : 0L, jdbc.queryForObject("SELECT COUNT(*) FROM transaction_outbox WHERE aggregate_id=? AND topic='fraud.detected'", Long.class, id));
    }

    // ------------------------------------------------------------------ helpers

    /** Stores the code the way TransactionEventConsumer does: as a hash, with the attempt count at zero. */
    private void armOtp(String id, String otp) {
        redis.opsForValue().set(OtpCodes.codeKey(id), otps.hash(id, otp), OtpCodes.TTL);
        redis.opsForValue().set(OtpCodes.attemptsKey(id), "0", OtpCodes.TTL);
    }

    /** Three wrong codes (wallet-plan D6): the first two are refused with a 400, and the third flags the transfer. */
    private void wrongOtpUntilFlagged(String id) {
        assertThrows(InvalidOtpException.class, () -> transfers.verifyOTP(id, "000000", new Caller(null, null, null)));
        assertThrows(InvalidOtpException.class, () -> transfers.verifyOTP(id, "000000", new Caller(null, null, null)));
        transfers.verifyOTP(id, "000000", new Caller(null, null, null));
    }

    private static String randomAccount() {
        return String.format("%010d", ThreadLocalRandom.current().nextLong(1_000_000_000L));
    }

    private void stubAccounts(String sender, String receiver, String senderStatus) {
        when(accountService.getAccount(sender)).thenReturn(new AccountInfo(sender, "owner-" + sender, senderStatus));
        when(accountService.getAccount(receiver)).thenReturn(new AccountInfo(receiver, "owner-" + receiver, "ACTIVE"));
    }

    private static TransactionRequest request(String sender, String receiver, String amount) {
        TransactionRequest request = new TransactionRequest();
        request.setSenderAccountNumber(sender);
        request.setReceiverAccountNumber(receiver);
        request.setAmount(new BigDecimal(amount));
        request.setType(TransactionType.TRANSFER);
        request.setDescription("ledger test");
        return request;
    }

    private static void assertLine(LedgerLine line, String account, String system, String side, String amount) {
        assertEquals(account, line.accountNumber(), "account");
        assertEquals(system, line.systemAccount(), "system account");
        assertEquals(side, line.side(), "side");
        assertEquals(amount, line.amount(), "amount");
        assertEquals("NGN", line.currency(), "currency");
    }

    private static Response failure(int status, String body) {
        Request request = Request.create(Request.HttpMethod.POST, "http://account-service/internal/v1/ledger/entries",
                Map.of(), null, StandardCharsets.UTF_8, null);
        return Response.builder().status(status).reason("refused").request(request).headers(Map.of())
                .body(body, StandardCharsets.UTF_8).build();
    }
}
