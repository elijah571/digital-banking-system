package org.elibanking.paymentservice.stripe;

import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.paymentservice.client.AccountClient;
import org.elibanking.paymentservice.entity.Payment;
import org.elibanking.paymentservice.entity.PaymentStatus;
import org.elibanking.paymentservice.exception.WebhookNotRecordedException;
import org.elibanking.paymentservice.outbox.OutboxWriter;
import org.elibanking.paymentservice.repository.PaymentRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Records a legacy (non-wallet) Stripe payment event. The payment status update and the payment_outbox row commit in one transaction, and
 * the Stripe event id is marked processed in the same unit so a redelivery changes nothing. A failure throws, so the webhook
 * answers 500 and Stripe retries. This mirrors {@link DepositEvents}; it is a separate bean so {@code @Transactional} applies when
 * {@link org.elibanking.paymentservice.service.PaymentService} delegates to it (a self-call would bypass the proxy).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEvents {

    /**
     * The legacy payment path's own payment_processed_event namespace, so a Stripe redelivery is recorded once. It is distinct from the
     * deposit path's "stripe-webhook" namespace: the two never handle the same event (a deposit intent carries a depositId and is
     * routed away before reaching here), and a separate namespace keeps each path's dedup rows cleanly its own.
     */
    static final String CONSUMER = "stripe-webhook-payment";
    static final String COMPLETED_TOPIC = "payment.completed";
    static final String FAILED_TOPIC = "payment.failed";

    private final JdbcTemplate jdbc;
    private final OutboxWriter payment_outbox;
    private final PaymentRepository paymentRepository;
    private final AccountClient accountClient;

    @Transactional
    public void recordCompleted(Event event, PaymentIntent paymentIntent) {
        if (alreadyProcessed(event)) {
            return;
        }

        Payment payment = paymentRepository.findByStripePaymentIntentId(paymentIntent.getId())
                .orElseThrow(() -> new RuntimeException("Payment not found for intent: " + paymentIntent.getId()));

        payment.setStripeChargeId(paymentIntent.getLatestCharge());
        payment.setStatus(PaymentStatus.COMPLETED);
        paymentRepository.save(payment);

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("paymentId", payment.getId());
        message.put("userId", accountClient.getAccount(payment.getAccountNumber()).ownerId());
        message.put("accountNumber", payment.getAccountNumber());
        message.put("amount", payment.getAmount());
        message.put("stripePaymentId", paymentIntent.getId());

        appendToOutbox(COMPLETED_TOPIC, event.getId(), payment.getId(), message);
        log.info("Payment completed: {}", payment.getId());
    }

    @Transactional
    public void recordFailed(Event event, PaymentIntent paymentIntent) {
        if (alreadyProcessed(event)) {
            return;
        }

        Payment payment = paymentRepository.findByStripePaymentIntentId(paymentIntent.getId())
                .orElseThrow(() -> new RuntimeException("Payment not found for intent: " + paymentIntent.getId()));

        String reason = paymentIntent.getLastPaymentError() != null
                ? paymentIntent.getLastPaymentError().getMessage()
                : "Payment failed via Stripe";

        payment.setStatus(PaymentStatus.FAILED);
        payment.setFailureReason(reason);
        paymentRepository.save(payment);

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("paymentId", payment.getId());
        message.put("userId", accountClient.getAccount(payment.getAccountNumber()).ownerId());
        message.put("accountNumber", payment.getAccountNumber());
        message.put("amount", payment.getAmount());
        message.put("reason", reason);

        appendToOutbox(FAILED_TOPIC, event.getId(), payment.getId(), message);
        log.warn("Payment failed: {}", payment.getId());
    }

    /**
     * Records the Stripe event id in payment_processed_event. Returns true if it was already there, so the caller stops without
     * re-publishing. A database error throws, so the transaction rolls back and Stripe retries.
     */
    private boolean alreadyProcessed(Event event) {
        try {
            jdbc.update("INSERT INTO payment_processed_event (consumer, event_id) VALUES (?, ?)", CONSUMER, event.getId());
            return false;
        } catch (DuplicateKeyException alreadyProcessed) {
            log.info("Stripe event {} was already recorded; nothing to do", event.getId());
            return true;
        } catch (DataAccessException e) {
            throw new WebhookNotRecordedException(event.getId(), e);
        }
    }

    /** Writes the payment event to the transactional payment_outbox, keyed and aggregated by the payment id; the relay publishes it. */
    private void appendToOutbox(String topic, String eventId, String paymentId, Map<String, Object> payload) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId);
        envelope.put("type", topic);
        envelope.put("version", 1);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("payload", payload);
        try {
            payment_outbox.append(topic, paymentId, paymentId, envelope);
        } catch (RuntimeException e) {
            throw new WebhookNotRecordedException(eventId, e);
        }
    }
}
