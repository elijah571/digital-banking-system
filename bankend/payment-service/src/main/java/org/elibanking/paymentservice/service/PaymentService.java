package org.elibanking.paymentservice.service;

import org.elibanking.common.web.Mask;
import com.stripe.Stripe;
import com.stripe.exception.EventDataObjectDeserializationException;
import com.stripe.exception.InvalidRequestException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Dispute;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.PaymentIntent;
import com.stripe.model.Refund;
import com.stripe.model.StripeObject;
import com.stripe.net.Webhook;
import com.stripe.param.PaymentIntentCreateParams;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.paymentservice.client.AccountClient;
import org.elibanking.paymentservice.dto.CreatePaymentRequest;
import org.elibanking.paymentservice.dto.PaymentOrderResponse;
import org.elibanking.paymentservice.entity.Payment;
import org.elibanking.paymentservice.entity.PaymentStatus;
import org.elibanking.paymentservice.exception.DepositNotRecordedException;
import org.elibanking.paymentservice.exception.PaymentAccessDeniedException;
import org.elibanking.paymentservice.repository.PaymentRepository;
import org.elibanking.paymentservice.security.Caller;
import org.elibanking.paymentservice.stripe.DepositEvents;
import org.elibanking.paymentservice.stripe.PaymentEvents;
import org.elibanking.paymentservice.stripe.StripeIntents;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
@Slf4j
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final AccountClient accountClient;
    private final DepositEvents deposits;
    private final PaymentEvents payments;
    private final StripeIntents intents;

    @Value("${stripe.secret-key}")
    private String secretKey;

    @Value("${stripe.publishable-key}")
    private String publishableKey;

    @Value("${stripe.webhook-secret}")
    private String webhookSecret;

    @PostConstruct
    public void init() {
        Stripe.apiKey = secretKey;
    }

    public PaymentOrderResponse createPaymentOrder(CreatePaymentRequest request, Caller caller) throws StripeException {
        // Users can only pay into their own accounts.
        if (!caller.isInternal()) {
            AccountClient.AccountInfo account = accountClient.getAccount(request.getAccountNumber());
            if (!caller.userId().equals(account.ownerId())) {
                throw new PaymentAccessDeniedException("You can only make payments to your own accounts");
            }
        }
        log.info("Creating payment intent for account: {}", Mask.account(request.getAccountNumber()));

        // Convert amount to smallest currency unit (e.g., cents)
        long convertedAmount = request.getAmount()
                .multiply(BigDecimal.valueOf(100))
                .longValueExact();

        PaymentIntentCreateParams params = PaymentIntentCreateParams.builder()
                .setAmount(convertedAmount)
                .setCurrency("usd")
                .setDescription(request.getDescription())
                .putMetadata("accountNumber", request.getAccountNumber())
                .setAutomaticPaymentMethods(
                        PaymentIntentCreateParams.AutomaticPaymentMethods.builder()
                                .setEnabled(true)
                                .build())
                .build();

        PaymentIntent paymentIntent = PaymentIntent.create(params);
        log.info("Stripe payment intent created: {}", paymentIntent.getId());

        // Save payment record
        Payment payment = new Payment();
        payment.setStripePaymentIntentId(paymentIntent.getId());
        payment.setAccountNumber(request.getAccountNumber());
        payment.setAmount(request.getAmount());
        payment.setCurrency("USD");
        payment.setStatus(PaymentStatus.CREATED);
        payment.setDescription(request.getDescription());

        Payment savedPayment = paymentRepository.save(payment);

        return new PaymentOrderResponse(
                savedPayment.getId(),
                paymentIntent.getId(),
                paymentIntent.getClientSecret(),
                request.getAmount(),
                "USD",
                "CREATED",
                publishableKey
        );
    }

    public void handleWebhook(String payload, String signatureHeader) {
        Event event;
        try {
            event = Webhook.constructEvent(payload, signatureHeader, webhookSecret);
        } catch (SignatureVerificationException e) {
            log.error("Stripe webhook signature verification failed: {}", e.getMessage());
            throw new IllegalArgumentException("Invalid Stripe webhook signature", e);
        }

        log.info("Received Stripe webhook: {}", event.getType());

        // A wallet deposit (wallet-plan 3.5) is recorded in the payment_outbox. A failure throws, so Stripe retries the event.
        PaymentIntent depositIntent = depositIntentOf(event);
        if (depositIntent != null) {
            if ("payment_intent.payment_failed".equals(event.getType()) && !closedAtStripe(event, depositIntent)) {
                return;
            }
            deposits.record(event, depositIntent, payload);
            return;
        }

        if (cardReversal(event)) {
            return;
        }

        // The legacy (non-wallet) payment path records the status change and the event in the payment_outbox in one transaction, and the
        // Stripe event id guards against a redelivery. A failure throws, so the webhook answers 500 and Stripe retries the event.
        switch (event.getType()) {
            case "payment_intent.succeeded" -> {
                PaymentIntent intent = extractPaymentIntent(event);
                if (intent != null) {
                    payments.recordCompleted(event, intent);
                }
            }
            case "payment_intent.payment_failed" -> {
                PaymentIntent intent = extractPaymentIntent(event);
                if (intent != null) {
                    payments.recordFailed(event, intent);
                }
            }
            default -> log.debug("Unhandled Stripe event type: {}", event.getType());
        }
    }

    /**
     * A chargeback or a refund: Stripe takes the money of a card payment out of our balance again, so the customer cannot keep it. A won
     * dispute or a failed refund brings it back. "funds_withdrawn" is used and not "created", because an inquiry moves no money yet.
     */
    private boolean cardReversal(Event event) {
        StripeObject object = switch (event.getType()) {
            case "charge.dispute.funds_withdrawn", "charge.dispute.funds_reinstated", "refund.created", "refund.updated", "refund.failed" ->
                    dataObject(event);
            default -> null;
        };
        if (object instanceof Dispute dispute) {
            deposits.recordReversal(event, dispute.getId(), dispute.getPaymentIntent(), dispute.getAmount(), dispute.getCurrency(),
                    "charge.dispute.funds_reinstated".equals(event.getType()));
            return true;
        }
        if (object instanceof Refund refund) {
            boolean ended = "failed".equals(refund.getStatus()) || "canceled".equals(refund.getStatus());
            if (ended || "refund.created".equals(event.getType())) {
                deposits.recordReversal(event, refund.getId(), refund.getPaymentIntent(), refund.getAmount(), refund.getCurrency(), ended);
            }
            return true;
        }
        return false;
    }

    /**
     * After a declined card, Stripe leaves the intent open for another card, but our deposit is over. So the intent is cancelled
     * before the failure is recorded. Without this, a second card could pay for a deposit that is already FAILED. False means that
     * the intent is paid or being paid, so there is no failure to record: the real outcome comes in its own event.
     */
    private boolean closedAtStripe(Event event, PaymentIntent intent) {
        try {
            String status = intents.cancel(intent.getId()).status();
            if ("canceled".equals(status)) {
                return true;
            }
            log.info("Stripe event {} is an old failure: the intent is {} now, so its outcome will arrive", event.getId(), status);
            return false;
        } catch (InvalidRequestException e) {
            if ("resource_missing".equals(e.getCode())) {
                return true;   // Stripe has no such intent, so nobody can pay it
            }
            throw new DepositNotRecordedException(event.getId(), e);
        } catch (StripeException e) {
            throw new DepositNotRecordedException(event.getId(), e);
        }
    }

    /** A succeeded or failed PaymentIntent that carries a depositId is a wallet deposit. Anything else is the legacy path. */
    private PaymentIntent depositIntentOf(Event event) {
        boolean paymentEvent = "payment_intent.succeeded".equals(event.getType())
                || "payment_intent.payment_failed".equals(event.getType());
        if (!paymentEvent) {
            return null;
        }
        PaymentIntent intent = extractPaymentIntent(event);
        return intent != null && intent.getMetadata() != null && intent.getMetadata().get("depositId") != null
                ? intent : null;
    }

    private PaymentIntent extractPaymentIntent(Event event) {
        if (dataObject(event) instanceof PaymentIntent paymentIntent) {
            return paymentIntent;
        }
        log.warn("Webhook data object is not a PaymentIntent for event type: {}", event.getType());
        return null;
    }

    private static StripeObject dataObject(Event event) {
        EventDataObjectDeserializer deserializer = event.getDataObjectDeserializer();
        StripeObject stripeObject = deserializer.getObject().orElse(null);

        if (stripeObject == null) {
            // API version mismatch between the account and the pinned SDK version
            try {
                stripeObject = deserializer.deserializeUnsafe();
            } catch (EventDataObjectDeserializationException e) {
                log.error("Unable to deserialize Stripe event data object: {}", e.getMessage());
                return null;
            }
        }

        return stripeObject;
    }
}
