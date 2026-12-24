package org.elibanking.accountservice.service;

import org.elibanking.common.web.Mask;
import org.elibanking.common.events.KafkaEventEnvelope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
@Slf4j
@RequiredArgsConstructor
public class AccountEventConsumer {

    private final AccountService accountService;

    /**
     * Consume fraud.detected event from Kafka.
     * Blocks the flagged account. A failure is thrown, so the event is retried (KafkaRetryConfig). Blocking twice changes nothing.
     * @param payload the message payload
     */
    @KafkaListener(topics = "fraud.detected", groupId = "account-service-group")
    public void consumeFraudDetected(@Payload Map<String, Object> payload) {
        Object value = KafkaEventEnvelope.payload(payload).get("accountNumber");
        if (!(value instanceof String accountNumber) || accountNumber.isBlank()) {
            throw new InvalidAccountEventException("fraud.detected event has no accountNumber");
        }
        log.info("Fraud detected - blocking account: {}", Mask.account(accountNumber));
        accountService.blockAccount(accountNumber);
    }
}
