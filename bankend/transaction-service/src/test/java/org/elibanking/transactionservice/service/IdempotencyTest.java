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
import org.elibanking.transactionservice.dto.PaymentAttempt;
import org.elibanking.transactionservice.dto.TransactionRequest;
import org.elibanking.transactionservice.dto.TransactionResponse;
import org.elibanking.transactionservice.entity.TransactionType;
import org.elibanking.transactionservice.exception.IdempotencyInProgressException;
import org.elibanking.transactionservice.exception.IdempotencyKeyMismatchException;
import org.elibanking.transactionservice.exception.TransactionRejectedException;
import org.elibanking.transactionservice.idempotency.IdempotencyService;
import org.elibanking.transactionservice.repository.TransactionRepository;
import org.elibanking.transactionservice.security.Caller;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * POST /api/v1/transactions with an Idempotency-Key (wallet-plan 3.6). The ledger is mocked; its own idempotency is tested in
 * account-service. The money-safety case is the crash after the transfer was saved: the retry resumes that transfer.
 */
@SpringBootTest(properties = {"transfer.pin-required=false", "internal-auth.private-key=" + TestServiceKeys.TRANSACTION,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS, "otp.hmac-key=transaction-service-test-otp-hmac-key-0123456789",
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC, "outbox.relay.enabled=false", "transfer.recovery.enabled=false", "transfer.own-bank-code=999"})
@Import(TestcontainersConfiguration.class)
class IdempotencyTest {

    private static final Caller INTERNAL = new Caller(null, null, null);
    private static final String SCOPE = "internal " + IdempotentTransfers.ROUTE;

    @Autowired
    IdempotentTransfers transfers;

    @Autowired
    IdempotencyService idempotency;

    @Autowired
    TransactionRepository transactions;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper json;

    @Autowired
    org.springframework.transaction.support.TransactionTemplate transaction;

    @MockitoBean
    AccountService accountService;

    @MockitoBean
    LedgerClient ledger;

    @MockitoBean
    WalletTransferClient wallet;

    @Test
    void aRepeatWithTheSameKeyAndBodyReturnsTheFirstResultAndMovesMoneyOnce() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver);
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        TransactionRequest request = request(sender, receiver, "100.00");
        String key = UUID.randomUUID().toString();

        TransactionResponse first = transfers.transfer(key, request, INTERNAL);
        TransactionResponse second = transfers.transfer(key, request, INTERNAL);

        assertEquals(first.getId(), second.getId(), "the repeat is the same transfer");
        assertEquals(1, transactions.findHistory(sender).size(), "one transfer exists");
        verify(ledger, times(1)).post(any());
    }

    @Test
    void anExternalTransferValidatesItsReferenceAndReplaysWalletAcceptance() {
        String sender = randomAccount();
        String receiver = randomAccount();
        String userId = "owner-" + sender;
        TransactionRequest request = request(sender, receiver, "100.00");
        request.setBankCode("058");
        request.setNameEnquiryRef("opaque-reference");
        Caller caller = new Caller(userId, "owner@example.test", "USER");
        String key = UUID.randomUUID().toString();
        when(wallet.validate(userId, "opaque-reference", "058", receiver))
                .thenReturn(new WalletTransferClient.Name("Destination Example"));
        when(wallet.transfer(eq(key), eq(userId), eq(sender), eq(receiver), eq("Destination Example"), eq("100.00"),
                eq("058"), eq("opaque-reference"), nullable(String.class), nullable(String.class)))
                .thenReturn(new WalletTransferClient.Reply(202, "{\"payoutId\":7,\"status\":\"APPROVED\"}"));

        IdempotentTransfers.ExternalReply first = transfers.externalTransfer(key, request, caller);
        IdempotentTransfers.ExternalReply replay = transfers.externalTransfer(key, request, caller);

        assertEquals(202, first.status());
        assertEquals(first.status(), replay.status());
        assertEquals(json.readTree(first.body()), json.readTree(replay.body()));
        verify(wallet, times(1)).validate(userId, "opaque-reference", "058", receiver);
        verify(wallet, times(1)).transfer(eq(key), eq(userId), eq(sender), eq(receiver), eq("Destination Example"),
                eq("100.00"), eq("058"), eq("opaque-reference"), nullable(String.class), nullable(String.class));
        assertTrue(transfers.isExternalBank("058"));
        assertFalse(transfers.isExternalBank("999"));
    }

    @Test
    void aRepeatWithTheSameKeyAndADifferentBodyIsRefusedAndMovesNothing() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver);
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        String key = UUID.randomUUID().toString();
        transfers.transfer(key, request(sender, receiver, "100.00"), INTERNAL);

        assertThrows(IdempotencyKeyMismatchException.class,
                () -> transfers.transfer(key, request(sender, receiver, "101.00"), INTERNAL));
        verify(ledger, times(1)).post(any());
    }

    /** A phone that sends the same payment many times at once. Each copy gets a clear answer, also when MySQL stops one to end a deadlock. */
    @Test
    void manyCopiesAtTheSameMomentGiveOneWinnerAndNoServerError() throws Exception {
        for (int round = 0; round < 15; round++) {
            String key = UUID.randomUUID().toString();
            List<Object> outcomes = Concurrently.sameCall(12, () -> idempotency.begin(SCOPE, key, IdempotencyService.hash("x"), Duration.ofMinutes(5)));
            assertEquals(1, Concurrently.count(outcomes, IdempotencyService.Begin.class), () -> "answers: " + outcomes);
            assertEquals(11, Concurrently.count(outcomes, IdempotencyInProgressException.class), () -> "answers: " + outcomes);
        }
    }

    @Test
    void aRepeatWhileTheFirstAttemptIsStillRunningIsRefused() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver);
        TransactionRequest request = request(sender, receiver, "100.00");
        String key = UUID.randomUUID().toString();
        // Another attempt holds the key with a live lease.
        idempotency.begin(SCOPE, key, IdempotencyService.hash(IdempotentTransfers.canonical(request)), Duration.ofMinutes(5));

        assertThrows(IdempotencyInProgressException.class, () -> transfers.transfer(key, request, INTERNAL));
        verify(ledger, times(0)).post(any());
    }

    @Test
    void aRetryAfterACrashResumesTheSameTransferAndMakesNoSecondOne() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver);
        when(ledger.post(any()))
                .thenThrow(FeignException.errorStatus("LedgerClient#post", failure(503, "{}")))
                .thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        TransactionRequest request = request(sender, receiver, "100.00");
        String key = UUID.randomUUID().toString();

        // The first attempt saves the transfer, and then the ledger is down.
        assertThrows(FeignException.class, () -> transfers.transfer(key, request, INTERNAL));
        String savedId = jdbc.queryForObject("SELECT transaction_id FROM transaction_idempotency_record WHERE idem_key = ?", String.class, key);
        assertEquals(1, transactions.findHistory(sender).size());

        // The first attempt is gone (its lease ends), and the retry takes over.
        jdbc.update("UPDATE transaction_idempotency_record SET lease_until = CURRENT_TIMESTAMP(6) - INTERVAL 1 MINUTE WHERE idem_key = ?", key);
        TransactionResponse resumed = transfers.transfer(key, request, INTERNAL);

        assertEquals(savedId, resumed.getId(), "the retry resumes the transfer the first attempt saved");
        assertEquals(1, transactions.findHistory(sender).size(), "no second transfer");
        ArgumentCaptor<LedgerEntryRequest> holds = ArgumentCaptor.forClass(LedgerEntryRequest.class);
        verify(ledger, times(2)).post(holds.capture());
        holds.getAllValues().forEach(hold -> assertEquals("tx-" + savedId + "-hold", hold.idempotencyKey(),
                "both attempts use the same hold key, so the ledger moves the money once"));
    }

    /** The first attempt was only slow, longer than its lease. The retry saved the transfer, so the first one must save nothing. */
    @Test
    void aKeyKeepsItsFirstTransferForGood() {
        String key = UUID.randomUUID().toString();
        idempotency.begin(SCOPE, key, IdempotencyService.hash("x"), Duration.ofMinutes(5));
        transaction.executeWithoutResult(status -> idempotency.recordTransaction(SCOPE, key, "transfer-of-the-retry"));

        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(
                status -> idempotency.recordTransaction(SCOPE, key, "transfer-of-the-slow-one")));

        assertEquals("transfer-of-the-retry", jdbc.queryForObject(
                "SELECT transaction_id FROM transaction_idempotency_record WHERE idem_key = ?", String.class, key));
    }

    @Test
    void aRefusedHoldIsReplayedAsTheSameRefusalWithoutAnotherLedgerCall() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver);
        when(ledger.post(any())).thenThrow(FeignException.errorStatus("LedgerClient#post",
                failure(422, "{\"detail\":\"Insufficient funds\"}")));
        TransactionRequest request = request(sender, receiver, "100.00");
        String key = UUID.randomUUID().toString();

        assertThrows(FeignException.class, () -> transfers.transfer(key, request, INTERNAL));
        TransactionRejectedException repeat = assertThrows(TransactionRejectedException.class,
                () -> transfers.transfer(key, request, INTERNAL));

        assertEquals("Hold refused by account-service (422)", repeat.getMessage());
        verify(ledger, times(1)).post(any());
    }

    @Test
    void theKeyIsRequired() {
        String sender = randomAccount();
        String receiver = randomAccount();

        assertThrows(IllegalArgumentException.class, () -> transfers.transfer(" ", request(sender, receiver, "10.00"), INTERNAL));
        verify(ledger, times(0)).post(any());
    }

    @Test
    void afterALostAnswerTheCustomerLearnsThatTheTransferWasAccepted() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver);
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        String key = UUID.randomUUID().toString();
        TransactionResponse sent = transfers.transfer(key, request(sender, receiver, "100.00"), owner(sender));

        PaymentAttempt answer = transfers.settle(key, owner(sender));

        assertEquals(PaymentAttempt.transfer(sent.getId()), answer);
        verify(wallet, times(0)).settle(any(), any());
    }

    @Test
    void aTransferThatNeverArrivedIsClosedSoALateRequestMovesNothing() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver);
        when(wallet.settle(any(), any())).thenReturn(NEVER);
        String key = UUID.randomUUID().toString();

        assertEquals(NEVER, transfers.settle(key, owner(sender)));
        assertEquals(NEVER, transfers.settle(key, owner(sender)), "asking again gives the same answer");
        // The first request was only slow, and it arrives now.
        assertThrows(IdempotencyKeyMismatchException.class,
                () -> transfers.transfer(key, request(sender, receiver, "100.00"), owner(sender)));

        assertEquals(0, transactions.findHistory(sender).size());
        verify(ledger, times(0)).post(any());
    }

    @Test
    void aTransferThatIsStillRunningIsNotCalledLost() {
        Caller caller = owner(randomAccount());
        String scope = caller.userId() + " " + IdempotentTransfers.ROUTE;
        String key = UUID.randomUUID().toString();
        idempotency.begin(scope, key, IdempotencyService.hash("x"), Duration.ofMinutes(5));

        assertEquals(PaymentAttempt.State.PROCESSING, transfers.settle(key, caller).state());
    }

    @Test
    void anAttemptThatDiedBeforeItSavedATransferIsClosedAndCanNotSaveOneLater() {
        String sender = randomAccount();
        Caller caller = owner(sender);
        String scope = caller.userId() + " " + IdempotentTransfers.ROUTE;
        String key = UUID.randomUUID().toString();
        TransactionRequest request = request(sender, randomAccount(), "100.00");
        idempotency.begin(scope, key, IdempotencyService.hash(IdempotentTransfers.canonical(request)), Duration.ofMinutes(5));
        jdbc.update("UPDATE transaction_idempotency_record SET lease_until = CURRENT_TIMESTAMP(6) - INTERVAL 1 MINUTE WHERE idem_key = ?", key);
        when(wallet.settle(caller.userId(), key)).thenReturn(NEVER);

        assertEquals(NEVER, transfers.settle(key, caller));

        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(
                status -> idempotency.recordTransaction(scope, key, "late-transfer")));
        assertThrows(IdempotencyKeyMismatchException.class, () -> transfers.transfer(key, request, caller));
    }

    @Test
    void anAttemptThatDiedAfterItSavedTheTransferIsAccepted() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver);
        when(ledger.post(any())).thenThrow(FeignException.errorStatus("LedgerClient#post", failure(503, "{}")));
        String key = UUID.randomUUID().toString();
        assertThrows(FeignException.class, () -> transfers.transfer(key, request(sender, receiver, "100.00"), owner(sender)));
        jdbc.update("UPDATE transaction_idempotency_record SET lease_until = CURRENT_TIMESTAMP(6) - INTERVAL 1 MINUTE WHERE idem_key = ?", key);

        PaymentAttempt answer = transfers.settle(key, owner(sender));

        assertEquals(PaymentAttempt.State.ACCEPTED, answer.state(), "the recovery job finishes this transfer, so a new one would be a second one");
        assertEquals(transactions.findHistory(sender).getFirst().getId(), answer.transactionId());
    }

    @Test
    void aRefusedTransferIsReportedAsRefused() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver);
        when(ledger.post(any())).thenThrow(FeignException.errorStatus("LedgerClient#post", failure(422, "{\"detail\":\"Insufficient funds\"}")));
        String key = UUID.randomUUID().toString();
        assertThrows(FeignException.class, () -> transfers.transfer(key, request(sender, receiver, "100.00"), owner(sender)));

        assertEquals(PaymentAttempt.State.REFUSED, transfers.settle(key, owner(sender)).state());
    }

    @Test
    void whenOnlyTheAnswerOfTheWalletWasLostTheWalletIsAsked() {
        String sender = randomAccount();
        String receiver = randomAccount();
        Caller caller = owner(sender);
        TransactionRequest request = request(sender, receiver, "100.00");
        request.setBankCode("058");
        request.setNameEnquiryRef("opaque-reference");
        String key = UUID.randomUUID().toString();
        when(wallet.validate(any(), any(), any(), any())).thenReturn(new WalletTransferClient.Name("Destination Example"));
        when(wallet.transfer(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenThrow(new WalletUnavailableException());
        assertThrows(WalletUnavailableException.class, () -> transfers.externalTransfer(key, request, caller));

        when(wallet.settle(caller.userId(), key)).thenThrow(new WalletUnavailableException()).thenReturn(PaymentAttempt.payout(7));
        assertThrows(WalletUnavailableException.class, () -> transfers.settle(key, caller), "no answer is never taken as 'nothing happened'");
        assertEquals(PaymentAttempt.payout(7), transfers.settle(key, caller));
    }

    @Test
    void anotherCustomerCanNotSeeOrCloseMyPayment() {
        String sender = randomAccount();
        String receiver = randomAccount();
        stubAccounts(sender, receiver);
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
        when(wallet.settle(any(), any())).thenReturn(NEVER);
        String key = UUID.randomUUID().toString();

        assertEquals(NEVER, transfers.settle(key, owner("somebody-else")));

        assertEquals("PROCESSING", transfers.transfer(key, request(sender, receiver, "100.00"), owner(sender)).getStatus().name());
        assertThrows(IllegalArgumentException.class, () -> transfers.settle("short", owner(sender)));
    }

    // ------------------------------------------------------------------ helpers

    private static final PaymentAttempt NEVER = new PaymentAttempt(PaymentAttempt.State.NEVER_RECEIVED, null, null, null);

    private static Caller owner(String account) {
        return new Caller("owner-" + account, "owner@example.test", "USER");
    }

    private void stubAccounts(String sender, String receiver) {
        when(accountService.getAccount(sender)).thenReturn(new AccountInfo(sender, "owner-" + sender, "ACTIVE"));
        when(accountService.getAccount(receiver)).thenReturn(new AccountInfo(receiver, "owner-" + receiver, "ACTIVE"));
    }

    private static TransactionRequest request(String sender, String receiver, String amount) {
        TransactionRequest request = new TransactionRequest();
        request.setSenderAccountNumber(sender);
        request.setReceiverAccountNumber(receiver);
        request.setAmount(new java.math.BigDecimal(amount));
        request.setType(TransactionType.TRANSFER);
        request.setDescription("idempotency test");
        return request;
    }

    private static String randomAccount() {
        return String.format("%010d", ThreadLocalRandom.current().nextLong(1_000_000_000L));
    }

    private static Response failure(int status, String body) {
        Request request = Request.create(Request.HttpMethod.POST, "http://account-service/internal/v1/ledger/entries",
                Map.of(), null, StandardCharsets.UTF_8, null);
        return Response.builder().status(status).reason("refused").request(request).headers(Map.of())
                .body(body, StandardCharsets.UTF_8).build();
    }
}
