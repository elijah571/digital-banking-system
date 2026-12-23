package org.elibanking.walletservice.withdrawal;

import org.elibanking.walletservice.Concurrently;
import org.elibanking.walletservice.TestTokens;
import org.elibanking.walletservice.TestcontainersConfiguration;
import org.elibanking.walletservice.client.AccountServiceClient;
import org.elibanking.walletservice.client.AccountServiceClient.AccountCheck;
import org.elibanking.walletservice.client.AccountServiceClient.PostResult;
import org.elibanking.walletservice.client.FraudClient;
import org.elibanking.walletservice.client.PaymentServiceClient;
import org.elibanking.walletservice.client.PaymentServiceClient.Resolution;
import org.elibanking.walletservice.enquiry.NameEnquiryService;
import org.elibanking.walletservice.pin.PinService;
import org.elibanking.walletservice.exception.RequestRefusedException;
import org.elibanking.walletservice.security.Caller;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WDR-1: a withdrawal is paid or refunded, never both. Real MySQL; the ledger, the fraud check and the provider are mocked.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class WithdrawalReleaseSafetyTest {

    private static final String OTHER_BANK = "001";
    private static final int ROUNDS = 50;

    /** The three ways a waiting payout ends with its money given back. */
    enum Ending {
        CANCELLED, REJECTED, EXPIRED
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    NameEnquiryService enquiries;
    @Autowired
    WithdrawalService withdrawals;
    @Autowired
    PayoutProcessor processor;
    @Autowired
    PayoutReleaseRecoveryJob releaseRecovery;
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
        when(accounts.postEntry(anyString(), anyString(), anyString(), anyString(), anyList()))
                .thenReturn(new PostResult(1L, false));
    }

    @ParameterizedTest
    @EnumSource(Ending.class)
    void anEndingAndAnApprovalAtOnceHaveExactlyOneWinner(Ending ending) throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Waiting payout = waitingPayout();

            List<Object> outcomes = Concurrently.together(
                    () -> end(ending, payout),
                    () -> withdrawals.approve(admin(), payout.id));

            boolean ended = succeeded(outcomes.get(0));
            boolean approved = succeeded(outcomes.get(1));
            assertEquals(1, (ended ? 1 : 0) + (approved ? 1 : 0), "round " + round + ": " + outcomes);
            assertEquals(ended ? ending.name() : "APPROVED", stateOf(payout.id));
            verifyReleases(payout.id, ended ? 1 : 0);
            if (ended) {
                processor.advance(payout.id);
                verifyNothingWasSent(payout.id);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Ending.class)
    void whenTheLedgerFailsThePayoutCannotBeApprovedAndRecoveryRefundsIt(Ending ending) throws Exception {
        Waiting payout = waitingPayout();
        when(accounts.postEntry(eq("OUTBOUND_RELEASE"), eq(finalKey(payout.id)), anyString(), anyString(), anyList()))
                .thenThrow(new IllegalStateException("ledger down"))
                .thenReturn(new PostResult(2L, false));

        end(ending, payout);

        assertEquals(ending.name(), stateOf(payout.id));
        assertEquals(1, releasePending(payout.id), "the refund is still owed");
        assertThrows(RequestRefusedException.class, () -> withdrawals.approve(admin(), payout.id));
        processor.advance(payout.id);
        verifyNothingWasSent(payout.id);

        makeOld(payout.id, 2);
        releaseRecovery.recover();
        releaseRecovery.recover();

        assertEquals(0, releasePending(payout.id));
        assertEquals(ending.name(), stateOf(payout.id));
        verifyReleases(payout.id, 2); // the failed try and the one that worked, under the same key
    }

    @Test
    void aCrashAfterTheReleaseIsFinishedWithTheSameKey() throws Exception {
        Waiting payout = waitingPayout();
        end(Ending.CANCELLED, payout);
        verifyReleases(payout.id, 1);
        // The ledger took the release, and the service stopped before it cleared the marker.
        jdbc.update("UPDATE outbound_payout SET release_pending = 1 WHERE id = ?", payout.id);
        makeOld(payout.id, 2);

        releaseRecovery.recover();

        verifyReleases(payout.id, 2); // the same key again: the ledger answers it as a replay
        assertEquals(0, releasePending(payout.id));
        assertEquals("CANCELLED", stateOf(payout.id));
    }

    @Test
    void aRefundThatKeepsFailingDoesNotBlockTheNextOne() throws Exception {
        Waiting broken = waitingPayout();
        Waiting healthy = waitingPayout();
        when(accounts.postEntry(eq("OUTBOUND_RELEASE"), eq(finalKey(broken.id)), anyString(), anyString(), anyList()))
                .thenThrow(new IllegalStateException("always fails"));
        when(accounts.postEntry(eq("OUTBOUND_RELEASE"), eq(finalKey(healthy.id)), anyString(), anyString(), anyList()))
                .thenThrow(new IllegalStateException("fails once"))
                .thenReturn(new PostResult(3L, false));
        end(Ending.CANCELLED, broken);
        end(Ending.CANCELLED, healthy);
        makeOld(broken.id, 10); // the oldest, so the job takes it first
        makeOld(healthy.id, 5);

        releaseRecovery.recover();

        assertEquals(1, releasePending(broken.id), "still owed, and tried again later");
        assertEquals(0, releasePending(healthy.id), "refunded in the same run");
    }

    // ------------------------------------------------------------------ helpers

    private record Waiting(long id, String user) {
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

    private Object end(Ending ending, Waiting payout) {
        return switch (ending) {
            case CANCELLED -> withdrawals.cancel(payout.user, payout.id);
            case REJECTED -> withdrawals.reject(admin(), payout.id, "not this one");
            case EXPIRED -> withdrawals.expire(payout.id);
        };
    }

    /** expire() answers false when a decision was made first. The others throw. */
    private static boolean succeeded(Object outcome) {
        return !(outcome instanceof Exception) && !Boolean.FALSE.equals(outcome);
    }

    private static Caller admin() {
        return new Caller("admin-" + UUID.randomUUID(), "admin@example.com", "Admin Example", "ADMIN");
    }

    private static String tenDigits() {
        return String.valueOf(ThreadLocalRandom.current().nextLong(1_000_000_000L, 10_000_000_000L));
    }

    private static String finalKey(long id) {
        return "out-" + id + "-final";
    }

    private void verifyReleases(long id, int count) {
        verify(accounts, times(count)).postEntry(eq("OUTBOUND_RELEASE"), eq(finalKey(id)), anyString(), anyString(), anyList());
    }

    private void verifyNothingWasSent(long id) {
        verify(payments, never()).sendPayout(eq("out-" + id), anyString(), anyString(), anyString(), any(), any());
    }

    private String stateOf(long id) {
        return jdbc.queryForObject("SELECT state FROM outbound_payout WHERE id = ?", String.class, id);
    }

    private int releasePending(long id) {
        return jdbc.queryForObject("SELECT release_pending FROM outbound_payout WHERE id = ?", Integer.class, id);
    }

    private void makeOld(long id, int minutes) {
        jdbc.update("UPDATE outbound_payout SET updated_at = DATE_SUB(created_at, INTERVAL ? MINUTE) WHERE id = ?", minutes, id);
    }
}
