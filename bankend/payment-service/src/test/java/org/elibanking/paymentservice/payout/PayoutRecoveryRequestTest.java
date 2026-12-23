package org.elibanking.paymentservice.payout;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.elibanking.paymentservice.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The wallet asks again when it heard nothing. That must save a lost payout, and must not start one again (MONEY-1). Real MySQL. */
@SpringBootTest(properties = {
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC,
        "internal-auth.private-key=" + TestServiceKeys.PAYMENT,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS,
        "payout.dispatch.delay-ms=3600000",
        "outbox.relay.enabled=false"})
@Import(TestcontainersConfiguration.class)
class PayoutRecoveryRequestTest {

    @Autowired
    PayoutDispatchService dispatch;
    @Autowired
    JdbcTemplate jdbc;

    @Test
    void aLostRequestIsSaved() {
        String key = key();
        dispatch.requested(request(key, true));
        assertEquals("PENDING_PROVIDER", state(key));
    }

    @Test
    void aPayoutThatIsHereAlreadyIsNotStartedAgain() {
        for (String state : new String[]{"PROCESSING", "AMBIGUOUS", "SUCCESS", "FAILED", "REQUIRES_MANUAL_REVIEW"}) {
            String key = key();
            dispatch.requested(request(key, false));
            jdbc.update("UPDATE payout_dispatch SET state = ?, retry_count = 5 WHERE payout_key = ?", state, key);
            dispatch.requested(request(key, true));
            assertEquals(state, state(key));
            assertEquals(5, jdbc.queryForObject("SELECT retry_count FROM payout_dispatch WHERE payout_key = ?", Integer.class, key));
        }
    }

    /** A person decided to send it again, after the providers said it was not paid. */
    @Test
    void anOperatorCanStillSendAPayoutInReviewAgain() {
        String key = key();
        dispatch.requested(request(key, false));
        jdbc.update("UPDATE payout_dispatch SET state = 'REQUIRES_MANUAL_REVIEW' WHERE payout_key = ?", key);
        dispatch.requested(request(key, false));
        assertEquals("PENDING_PROVIDER", state(key));
    }

    private String state(String key) {
        return jdbc.queryForObject("SELECT state FROM payout_dispatch WHERE payout_key = ?", String.class, key);
    }

    private static String key() {
        return "out-" + ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
    }

    private static Map<String, Object> request(String key, boolean recovery) {
        Map<String, Object> payload = new HashMap<>(Map.of("payoutKey", key, "idempotencyKey", key, "provider", "flutterwave", "amount", "250.00",
                "currency", "NGN", "bankCode", "044", "destinationAccountNumber", "0123456789", "destinationAccountName", "A Customer"));
        if (recovery) {
            payload.put("recovery", true);
        }
        return Map.of("eventId", UUID.randomUUID().toString(), "payload", payload);
    }
}
