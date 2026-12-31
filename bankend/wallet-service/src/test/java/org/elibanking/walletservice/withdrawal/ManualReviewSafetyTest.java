package org.elibanking.walletservice.withdrawal;

import org.elibanking.walletservice.TestTokens;
import org.elibanking.walletservice.TestcontainersConfiguration;
import org.elibanking.walletservice.client.AccountServiceClient;
import org.elibanking.walletservice.client.AccountServiceClient.AccountCheck;
import org.elibanking.walletservice.client.AccountServiceClient.PostResult;
import org.elibanking.walletservice.client.FraudClient;
import org.elibanking.walletservice.client.PaymentServiceClient;
import org.elibanking.walletservice.client.PaymentServiceClient.PayoutStatus;
import org.elibanking.walletservice.client.PaymentServiceClient.Resolution;
import org.elibanking.walletservice.enquiry.NameEnquiryService;
import org.elibanking.walletservice.pin.PinService;
import org.elibanking.walletservice.exception.RequestRefusedException;
import org.elibanking.walletservice.security.Caller;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A payout in manual review is refunded or sent again only when every provider says it was not paid (MONEY-1), a lost message does not
 * leave the money on hold, and a late message does not block the queue. Real MySQL; the ledger and the provider are mocked.
 */
@SpringBootTest(properties = "payout.provider=flutterwave")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ManualReviewSafetyTest {

    private static final String OTHER_BANK = "001";

    @Autowired
    MockMvc mvc;
    @Autowired
    NameEnquiryService enquiries;
    @Autowired
    WithdrawalService withdrawals;
    @Autowired
    PayoutProcessor processor;
    @Autowired
    PayoutOperations operations;
    @Autowired
    PayoutEventConsumer events;
    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    AccountServiceClient accounts;
    @MockitoBean
    PaymentServiceClient payments;
    @MockitoBean
    PinService pins;
    @MockitoBean
    FraudClient fraud;

    @BeforeEach
    void theLedgerAccepts() {
        jdbc.update("UPDATE outbound_payout SET state = 'FAILED' WHERE state IN ('PENDING_PROVIDER', 'AMBIGUOUS', 'PROCESSING', 'APPROVED', 'REQUESTED')");
        when(accounts.postEntry(anyString(), anyString(), anyString(), anyString(), anyList()))
                .thenReturn(new PostResult(1L, false));
    }

    @Test
    void aPayoutThatNoProviderPaidIsRefunded() throws Exception {
        Waiting payout = inReview();
        providerSays(payout, "flutterwave", "NOT_FOUND");
        providerSays(payout, "monnify", "FAILED");
        operations.cancelAndRefund(admin(), payout.id, "bank is down");
        assertEquals("FAILED", stateOf(payout.id));
        verifyPosted("OUTBOUND_RELEASE", payout.id, 1);
    }

    /** The money already left through the first or the second provider. A refund now would pay the customer twice. */
    @ParameterizedTest
    @ValueSource(strings = {"flutterwave", "monnify"})
    void aPayoutThatWasPaidIsNeverRefundedOrSentAgain(String paidBy) throws Exception {
        for (boolean refund : new boolean[]{true, false}) {
            Waiting payout = inReview();
            providerSays(payout, "flutterwave", "NOT_FOUND");
            providerSays(payout, "monnify", "NOT_FOUND");
            providerSays(payout, paidBy, "SUCCESS");
            RequestRefusedException refused = assertThrows(RequestRefusedException.class, () -> act(refund, payout));
            assertEquals(409, refused.status().value());
            assertEquals("COMPLETED", stateOf(payout.id), "it is settled instead");
            verifyPosted("OUTBOUND_RELEASE", payout.id, 0);
            verifyPosted("OUTBOUND_SETTLE", payout.id, 1);
            assertEquals(paidBy, jdbc.queryForObject("SELECT active_provider FROM outbound_payout WHERE id = ?", String.class, payout.id));
        }
    }

    @Test
    void whenAProviderIsUnsureOrDoesNotAnswerNothingHappens() throws Exception {
        for (boolean refund : new boolean[]{true, false}) {
            Waiting pending = inReview();
            providerSays(pending, "flutterwave", "PENDING");
            providerSays(pending, "monnify", "NOT_FOUND");
            assertThrows(RequestRefusedException.class, () -> act(refund, pending));
            Waiting silent = inReview();
            providerSays(silent, "flutterwave", "NOT_FOUND");
            when(payments.payoutStatusDetails("out-" + silent.id, "monnify")).thenThrow(new IllegalStateException("no answer"));
            assertThrows(RuntimeException.class, () -> act(refund, silent));
            for (Waiting payout : new Waiting[]{pending, silent}) {
                assertEquals("REQUIRES_MANUAL_REVIEW", stateOf(payout.id));
                verifyPosted("OUTBOUND_RELEASE", payout.id, 0);
            }
        }
    }

    @Test
    void staffCannotDecideTheirOwnPayout() throws Exception {
        Waiting payout = inReview();
        providerSays(payout, "flutterwave", "NOT_FOUND");
        providerSays(payout, "monnify", "NOT_FOUND");
        Caller owner = new Caller(payout.user, "me@example.com", "Me", "ADMIN");
        assertEquals(403, assertThrows(RequestRefusedException.class, () -> operations.cancelAndRefund(owner, payout.id, "mine")).status().value());
        assertEquals(403, assertThrows(RequestRefusedException.class, () -> operations.reroute(owner, payout.id, "monnify")).status().value());
        assertEquals("REQUIRES_MANUAL_REVIEW", stateOf(payout.id));
    }

    /** payment-service never got the request. Without this, the money stays on hold forever. */
    @Test
    void aLostPayoutRequestIsSentAgain() throws Exception {
        Waiting payout = queued();
        providerSays(payout, "flutterwave", "NOT_FOUND");
        assertEquals(1, requestsFor(payout.id));
        processor.processDue();
        assertEquals(1, requestsFor(payout.id), "a young one is left alone");
        makeOld(payout.id, 15);
        processor.processDue();
        processor.processDue();
        assertEquals(2, requestsFor(payout.id), "asked again once, and then it waits again");
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM wallet_outbox WHERE topic = 'payout.requested' AND payload LIKE ?"
                + " AND payload LIKE '%recovery%'", Integer.class, "%\"out-" + payout.id + "\"%"));
        assertEquals("PENDING_PROVIDER", stateOf(payout.id));
    }

    /** The provider paid it, and the message about that was lost. */
    @ParameterizedTest
    @ValueSource(strings = {"PENDING_PROVIDER", "AMBIGUOUS"})
    void aLostAnswerIsFoundByAskingTheProvider(String state) throws Exception {
        Waiting payout = queued();
        jdbc.update("UPDATE outbound_payout SET state = ? WHERE id = ?", state, payout.id);
        providerSays(payout, "flutterwave", "SUCCESS");
        makeOld(payout.id, 15);
        processor.processDue();
        assertEquals("COMPLETED", stateOf(payout.id));
        verifyPosted("OUTBOUND_SETTLE", payout.id, 1);
    }

    /** The topics have no order between them, so "ambiguous" can arrive after "success". It must not be retried forever. */
    @ParameterizedTest
    @ValueSource(strings = {"payment.payout.ambiguous", "payment.payout.review_required", "payment.payout.processing", "payment.payout.failed"})
    void aLateMessageAboutAFinishedPayoutIsIgnored(String type) throws Exception {
        Waiting payout = queued();
        providerSays(payout, "flutterwave", "SUCCESS");
        events.receive(event("payment.payout.success", payout.id, "flutterwave"));
        assertEquals("COMPLETED", stateOf(payout.id));
        events.receive(event(type, payout.id, "monnify"));
        assertEquals("COMPLETED", stateOf(payout.id));
        assertEquals("flutterwave", jdbc.queryForObject("SELECT active_provider FROM outbound_payout WHERE id = ?", String.class, payout.id),
                "the provider that paid stays, because a reversal needs it");
        verifyPosted("OUTBOUND_RELEASE", payout.id, 0);
    }

    /** A transfer to another bank waits for an admin like a withdrawal does. */
    @Test
    void aTransferToAnotherBankCanBeApprovedAndRejected() throws Exception {
        Waiting good = waitingPayout();
        Waiting bad = waitingPayout();
        jdbc.update("UPDATE outbound_payout SET type = 'EXTERNAL_TRANSFER' WHERE id IN (?, ?)", good.id, bad.id);
        Caller owner = new Caller(good.user, "me@example.com", "Me", "ADMIN");
        assertEquals(403, assertThrows(RequestRefusedException.class, () -> withdrawals.approve(owner, good.id)).status().value());
        assertEquals("PENDING_PROVIDER", withdrawals.approve(admin(), good.id).status());
        assertEquals("REJECTED", withdrawals.reject(admin(), bad.id, "not this one").status());
        verifyPosted("OUTBOUND_RELEASE", bad.id, 1);
    }

    /** The customer froze the account while the payout waited, for example because a thief asked for it. */
    @Test
    void aPayoutOfAFrozenAccountCannotBeApprovedButCanBeRejected() throws Exception {
        Waiting payout = waitingPayout();
        when(accounts.check(anyString())).thenReturn(new AccountCheck(payout.user, "BLOCKED", "NGN"));

        assertEquals(409, assertThrows(RequestRefusedException.class, () -> withdrawals.approve(admin(), payout.id)).status().value());
        assertEquals("PENDING_APPROVAL", stateOf(payout.id));
        assertEquals("REJECTED", withdrawals.reject(admin(), payout.id, "stolen phone").status());
        verifyPosted("OUTBOUND_RELEASE", payout.id, 1);
    }

    // ------------------------------------------------------------------ helpers

    private record Waiting(long id, String user) {
    }

    private void act(boolean refund, Waiting payout) {
        if (refund) {
            operations.cancelAndRefund(admin(), payout.id, "refund it");
        } else {
            operations.reroute(admin(), payout.id, "monnify");
        }
    }

    /** Approved, and waiting for payment-service to send it. */
    private Waiting queued() throws Exception {
        Waiting payout = waitingPayout();
        withdrawals.approve(admin(), payout.id);
        assertEquals("PENDING_PROVIDER", stateOf(payout.id));
        return payout;
    }

    private Waiting inReview() throws Exception {
        Waiting payout = queued();
        events.receive(event("payment.payout.review_required", payout.id, "flutterwave"));
        assertEquals("REQUIRES_MANUAL_REVIEW", stateOf(payout.id));
        return payout;
    }

    private void providerSays(Waiting payout, String provider, String status) {
        when(payments.payoutStatusDetails("out-" + payout.id, provider))
                .thenReturn(new PayoutStatus(status, "out-" + payout.id, "5000.00", "NGN"));
    }

    private static String event(String type, long id, String provider) {
        return "{\"type\":\"" + type + "\",\"eventId\":\"" + UUID.randomUUID() + "\",\"payload\":{\"payoutKey\":\"out-" + id
                + "\",\"providerName\":\"" + provider + "\",\"reason\":\"test\"}}";
    }

    private int requestsFor(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM wallet_outbox WHERE topic = 'payout.requested' AND payload LIKE ?", Integer.class,
                "%\"out-" + id + "\"%");
    }

    private void verifyPosted(String type, long id, int count) {
        verify(accounts, times(count)).postEntry(eq(type), eq("out-" + id + "-final"), anyString(), anyString(), anyList());
    }

    /** A payout that waits for an admin, because the fraud check gave no answer. */
    private Waiting waitingPayout() throws Exception {
        String user = "user-" + UUID.randomUUID();
        String account = tenDigits();
        String destination = tenDigits();
        when(payments.resolveAccount(eq(OTHER_BANK), eq(destination))).thenReturn(new Resolution("FOUND", "Bob Example"));
        when(pins.check(eq(user), anyString(), eq(user))).thenReturn(new PinService.Check(PinService.Outcome.VALID, 0));
        when(accounts.check(account)).thenReturn(new AccountCheck(user, "ACTIVE", "NGN"));
        when(accounts.dailyLimit(account)).thenReturn(new BigDecimal("1000000.00"));
        when(fraud.check(eq("WITHDRAWAL"), eq(account), any())).thenReturn(Optional.empty());
        String ref = enquiries.enquire(user, OTHER_BANK, destination).ref();

        String body = mvc.perform(post("/api/v1/wallet/withdrawals")
                        .header("Authorization", "Bearer " + TestTokens.userToken(user, "USER"))
                        .header("Idempotency-Key", "wd-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountNumber\":\"" + account + "\",\"amount\":\"5000.00\",\"bankCode\":\"" + OTHER_BANK
                                + "\",\"destinationAccountNumber\":\"" + destination + "\",\"nameEnquiryRef\":\"" + ref
                                + "\",\"pin\":\"1234\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andReturn().getResponse().getContentAsString();
        return new Waiting(new tools.jackson.databind.ObjectMapper().readTree(body).get("payoutId").asLong(), user);
    }

    private static Caller admin() {
        return new Caller("admin-" + UUID.randomUUID(), "admin@example.com", "Admin Example", "ADMIN");
    }

    private static String tenDigits() {
        return String.valueOf(ThreadLocalRandom.current().nextLong(1_000_000_000L, 10_000_000_000L));
    }

    private String stateOf(long id) {
        return jdbc.queryForObject("SELECT state FROM outbound_payout WHERE id = ?", String.class, id);
    }

    private void makeOld(long id, int minutes) {
        jdbc.update("UPDATE outbound_payout SET updated_at = DATE_SUB(updated_at, INTERVAL ? MINUTE) WHERE id = ?", minutes, id);
    }
}
