package org.elibanking.paymentservice.payout;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.elibanking.paymentservice.TestcontainersConfiguration;
import org.elibanking.paymentservice.outbox.OutboxWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Flutterwave does not answer in time, says "not found" one second later, and pays a minute after that. The whole flow with real MySQL:
 * the money must leave once, on one rail.
 */
@SpringBootTest(properties = {
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC,
        "internal-auth.private-key=" + TestServiceKeys.PAYMENT,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS,
        "payout.dispatch.delay-ms=3600000",
        "outbox.relay.enabled=false"})
@Import(TestcontainersConfiguration.class)
class PayoutTimeoutFailoverTest {

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    OutboxWriter outbox;
    @Autowired
    TransactionTemplate tx;

    private final Rail flutterwave = new Rail("flutterwave");
    private final Rail monnify = new Rail("monnify");
    private PayoutDispatchService service;
    private String key;

    @BeforeEach
    void aPayoutThatTimesOutAtFlutterwave() {
        jdbc.update("DELETE FROM payout_dispatch");
        service = new PayoutDispatchService(jdbc, new ObjectMapper(), new ResilientPayoutRouter(flutterwave, monnify), outbox, tx);
        key = "out-" + ThreadLocalRandom.current().nextLong(1, 1_000_000_000);
        service.requested(Map.of("eventId", UUID.randomUUID().toString(), "payload", Map.of("payoutKey", key, "idempotencyKey", key,
                "provider", "flutterwave", "amount", "250.00", "currency", "NGN", "bankCode", "044",
                "destinationAccountNumber", "0123456789", "destinationAccountName", "A Customer")));
        flutterwave.timesOut = true;
        service.dispatchDue();
    }

    @Test
    void aLatePaymentAtTheFirstRailIsFoundAndTheSecondRailNeverSends() {
        assertEquals("AMBIGUOUS", state());
        service.reconcileAmbiguous();
        service.dispatchDue();
        assertEquals("AMBIGUOUS", state(), "nothing happens before the wait is over");

        flutterwave.status = PayoutProvider.PayoutStatus.SUCCESS;   // the slow request arrived after all
        fiveMinutesLater();

        assertEquals("SUCCESS", state());
        assertEquals(0, monnify.sends);
        assertEquals(1, flutterwave.sends);
    }

    @Test
    void afterTheWaitTheSecondRailSendsOnceAndTheFirstIsNotTriedAgain() {
        fiveMinutesLater();
        dispatchNow();

        assertEquals("PROCESSING", state());
        assertEquals("monnify", rail());
        assertEquals(1, monnify.sends);
        assertEquals(1, flutterwave.sends, "a second request there could be paid too");
    }

    @Test
    void whenMonnifyTimesOutTooThePayoutWaitsAndStaysThere() {
        monnify.timesOut = true;
        fiveMinutesLater();
        dispatchNow();
        assertEquals("AMBIGUOUS", state());

        monnify.timesOut = false;
        fiveMinutesLater();
        dispatchNow();

        assertEquals("PROCESSING", state());
        assertEquals("monnify", rail());
        assertEquals(1, flutterwave.sends);
    }

    @Test
    void aPayoutThatFlutterwaveAcceptedNeverMovesToTheOtherRail() {
        jdbc.update("UPDATE payout_dispatch SET provider_reference='flw-1' WHERE payout_key=?", key);
        flutterwave.timesOut = false;
        fiveMinutesLater();
        dispatchNow();

        assertEquals("flutterwave", rail());
        assertEquals(0, monnify.sends);
    }

    private void fiveMinutesLater() {
        jdbc.update("UPDATE payout_dispatch SET updated_at=DATE_SUB(NOW(6),INTERVAL 6 MINUTE) WHERE payout_key=?", key);
        service.reconcileAmbiguous();
    }

    private void dispatchNow() {
        jdbc.update("UPDATE payout_dispatch SET next_retry_at=NULL WHERE payout_key=?", key);
        service.dispatchDue();
    }

    private String state() {
        return jdbc.queryForObject("SELECT state FROM payout_dispatch WHERE payout_key=?", String.class, key);
    }

    private String rail() {
        return jdbc.queryForObject("SELECT active_provider FROM payout_dispatch WHERE payout_key=?", String.class, key);
    }

    private static final class Rail implements PayoutProvider {
        final String name;
        int sends;
        boolean timesOut;
        PayoutStatus status = PayoutStatus.NOT_FOUND;

        Rail(String name) { this.name = name; }

        @Override public String getProviderName() { return name; }
        @Override public List<Bank> listBanks() { return List.of(); }
        @Override public Resolution resolveAccount(String bankCode, String accountNumber) { return new Resolution(Outcome.FOUND, "A Customer"); }
        @Override public SendResult send(String key, BigDecimal amount, String bankCode, String accountNumber, String accountName, String narration) {
            sends++;
            if (timesOut) throw new IllegalStateException("read timeout");
            return new SendResult(name + "-ref", SendStatus.ACCEPTED);
        }
        @Override public PayoutStatus getStatus(String key) { return status; }
        @Override public StatusResult getStatusDetails(String key) { return new StatusResult(status, key, new BigDecimal("250.00"), "NGN"); }
    }
}
