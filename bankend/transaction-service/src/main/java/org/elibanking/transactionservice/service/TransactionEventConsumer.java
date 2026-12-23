package org.elibanking.transactionservice.service;

import org.elibanking.common.events.KafkaEventEnvelope;
import org.elibanking.transactionservice.exception.TransactionNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.transactionservice.entity.Transaction;
import org.elibanking.transactionservice.entity.TransactionStatus;
import org.elibanking.transactionservice.repository.TransactionRepository;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/** Applies the fraud results. A failure is thrown, so the event is retried, and then kept in a dead-letter topic (KafkaRetryConfig). */
@Service
@Slf4j
public class TransactionEventConsumer {

    private final TransactionalService transactionalService;
    private final TransactionRepository transactionRepository;
    private final RedisTemplate<String, String> redisTemplate;
    private final OtpCodes otps;

    public TransactionEventConsumer(TransactionalService transactionalService,
                                    TransactionRepository transactionRepository,
                                    RedisTemplate<String, String> redisTemplate,
                                    OtpCodes otps) {
        this.transactionalService = transactionalService;
        this.transactionRepository = transactionRepository;
        this.redisTemplate = redisTemplate;
        this.otps = otps;
    }

    @KafkaListener(topics = "transaction.verification.required", groupId = "transaction-service-group")
    public void consumeVerificationRequired(@Payload Map<String, Object> event) {
        Map<String, Object> payload = KafkaEventEnvelope.payload(event);
        KafkaEventEnvelope.withContext(event, () -> handleVerificationRequired(payload));
    }

    private void handleVerificationRequired(Map<String, Object> payload) {
        String transactionId = transactionIdOf(payload);
        String reason = (String) payload.get("reason");
        log.info("Verification required - transaction: {} reason: {}", transactionId, reason);

        Transaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException("Transaction not found: " + transactionId));
        if (transaction.getStatus() != TransactionStatus.PROCESSING) {
            log.info("Transaction {} is not in PROCESSING state (Current: {}) - skipping",
                    transactionId, transaction.getStatus());
            return;
        }
        if (transaction.getHeldAt() == null) {
            throw new IllegalStateException("Verification result arrived before transfer hold: " + transactionId);
        }

        transactionalService.startVerification(transactionId, () -> {
            Map<String, Object> otpEvent = new HashMap<>();
            otpEvent.put("transactionId", transactionId);
            otpEvent.put("userId", transaction.getSenderUserId());
            otpEvent.put("accountNumber", payload.get("accountNumber"));
            otpEvent.put("reason", reason);
            otpEvent.put("otp", newCode(transactionId));
            otpEvent.put("amount", payload.get("amount"));
            return otpEvent;
        });
    }

    /** Only a keyed hash is kept in Redis. The code itself goes once, to notification-service, on its own topic. */
    private String newCode(String transactionId) {
        String otp = otps.generate();
        redisTemplate.delete(OtpCodes.decisionKey(transactionId)); // a decision from an earlier round must not block this one
        redisTemplate.opsForValue().set(OtpCodes.codeKey(transactionId), otps.hash(transactionId, otp), OtpCodes.TTL);
        redisTemplate.opsForValue().set(OtpCodes.attemptsKey(transactionId), "0", OtpCodes.TTL);
        log.info("OTP generated for transaction: {} expires in {} minutes", transactionId, OtpCodes.TTL.toMinutes());
        return otp;
    }

    @KafkaListener(topics = "fraud.check.clean", groupId = "transaction-service-group")
    public void consumeFraudCheckCleanResult(@Payload Map<String, Object> event) {
        Map<String, Object> payload = KafkaEventEnvelope.payload(event);
        KafkaEventEnvelope.withContext(event, () -> handleFraudCheckCleanResult(payload));
    }

    private void handleFraudCheckCleanResult(Map<String, Object> payload) {
        transactionalService.processCleanResult(transactionIdOf(payload));
    }

    private static String transactionIdOf(Map<String, Object> payload) {
        if (!(payload.get("transactionId") instanceof String transactionId) || transactionId.isBlank()) {
            throw new InvalidTransactionEventException("the event has no transactionId");
        }
        return transactionId;
    }
}
