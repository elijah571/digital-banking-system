package org.elibanking.walletservice.withdrawal;

import lombok.extern.slf4j.Slf4j;
import org.elibanking.common.web.RequestIdContext;
import org.elibanking.walletservice.outbox.OutboxWriter;
import org.elibanking.walletservice.payout.OutboundPayoutRepository;
import org.elibanking.walletservice.payout.OutboundPayoutStateMachine;
import org.elibanking.walletservice.payout.OutboundPayout;
import org.elibanking.walletservice.payout.PayoutState;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Provider webhook messages are triggers only; the processor asks the provider for the authoritative status. */
@Slf4j
@Component
public class PayoutEventConsumer {

    static final String CONSUMER = "wallet-payout";
    static final String ALERT_TOPIC = "wallet.payout.alert";

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final OutboundPayoutRepository payouts;
    private final PayoutProcessor processor;
    private final OutboxWriter wallet_outbox;

    public PayoutEventConsumer(JdbcTemplate jdbc, ObjectMapper mapper, OutboundPayoutRepository payouts,
                               PayoutProcessor processor, OutboxWriter wallet_outbox) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.payouts = payouts;
        this.processor = processor;
        this.wallet_outbox = wallet_outbox;
    }

    @KafkaListener(topics = {"payment.payout.success", "payment.payout.failed", "payment.payout.reversed",
            "payment.payout.processing", "payment.payout.ambiguous", "payment.payout.retrying",
            "payment.payout.review_required", "payment.payout.updated"},
            groupId = "wallet-service-group")
    @Transactional
    public void receive(String message) {
        JsonNode event = mapper.readTree(message);
        RequestIdContext.withId(event.path("correlationId").asString(null), () -> receiveEvent(event));
    }

    private void receiveEvent(JsonNode event) {
        String eventId = event.path("eventId").asText();
        String payoutKey = event.path("payload").path("payoutKey").asText();
        String type = event.path("type").asText();
        if (eventId.isBlank() || !payoutKey.matches("out-[1-9][0-9]*")) {
            throw new IllegalArgumentException("payout event is missing its event id or payout key");
        }
        try {
            jdbc.update("INSERT INTO wallet_processed_event (consumer, event_id) VALUES (?, ?)", CONSUMER, eventId);
        } catch (DuplicateKeyException duplicate) {
            log.info("payout event {} was already applied", eventId);
            return;
        }
        long id = Long.parseLong(payoutKey.substring(4));
        if (payouts.findById(id).isEmpty()) {
            alert(payoutKey, eventId, "payout event references a payout not found in wallet-service");
            return;
        }
        try {
            String provider = event.path("payload").path("providerName").asText(null);
            OutboundPayout payout = payouts.findById(id).orElseThrow();
            if (OutboundPayoutStateMachine.finished(payout.getState())) {
                // The topics have no order between them, so an old message can arrive after the end. Only a bank reversal still counts.
                if ("payment.payout.reversed".equals(type)) processor.reverseIfReversed(id);
                else log.info("late event {} for payout {}, which is {}; nothing to do", type, id, payout.getState());
                return;
            }
            if (provider != null && !provider.isBlank()) {
                payout.setActiveProvider(provider);
            }
            if (event.path("payload").path("retryCount").canConvertToInt()) {
                payout.setRetryCount(event.path("payload").path("retryCount").intValue());
            }
            String failure = event.path("payload").path("reason").asText(null);
            payout.setFailureReason(failure == null || failure.isBlank() ? null : failure);
            if ("payment.payout.ambiguous".equals(type)) {
                txMove(id, PayoutState.AMBIGUOUS, "provider result is ambiguous; waiting for reconciliation");
                return;
            }
            if ("payment.payout.review_required".equals(type)) {
                txMove(id, PayoutState.REQUIRES_MANUAL_REVIEW, event.path("payload").path("reason").asText("provider retries exhausted"));
                return;
            }
            if ("payment.payout.retrying".equals(type)) return;
            if ("payment.payout.processing".equals(type) && payouts.findById(id).orElseThrow().getState() == PayoutState.PENDING_PROVIDER) {
                txMove(id, PayoutState.PROCESSING, "provider accepted the transfer");
            }
            if ("payment.payout.reversed".equals(type) && processor.reverseIfReversed(id)) {
                return;
            }
            processor.advance(id);
        } catch (PayoutProcessor.ProviderStatusMismatchException mismatch) {
            alert(payoutKey, eventId, mismatch.getMessage());
        }
    }

    private void txMove(long id, PayoutState to, String reason) {
        PayoutState from = payouts.findById(id).orElseThrow().getState();
        if (from != to && !OutboundPayoutStateMachine.allowed(from, to)) {
            log.info("late event for payout {}: it is {} and does not go to {}", id, from, to);   // a retry would never succeed
            return;
        }
        processor.applyProviderTransition(id, to, reason);
    }

    private void alert(String payoutKey, String eventId, String reason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("payoutKey", payoutKey);
        payload.put("eventId", eventId);
        payload.put("reason", reason);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", "alert:" + eventId);
        envelope.put("type", ALERT_TOPIC);
        envelope.put("version", 1);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("correlationId", RequestIdContext.current().orElse(null));
        envelope.put("payload", payload);
        wallet_outbox.append(ALERT_TOPIC, payoutKey, payoutKey, envelope);
    }
}
