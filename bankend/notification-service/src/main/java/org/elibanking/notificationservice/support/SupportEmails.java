package org.elibanking.notificationservice.support;

import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.NewTopic;
import org.elibanking.common.events.KafkaEventEnvelope;
import org.elibanking.notificationservice.service.CustomerEmailTemplates;
import org.elibanking.notificationservice.service.CustomerMessages;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Map;

/**
 * The emails about support tickets. They go through Kafka, so a slow mail server does not make the customer wait, and a failed email is
 * tried again. The staff email goes to {@code OPS_ALERT_EMAIL}.
 */
@Slf4j
@Component
public class SupportEmails {

    static final String TOPIC = "support.email.requested";

    private final KafkaTemplate<String, Object> kafka;
    private final CustomerMessages messages;
    private final String staffEmail;

    public SupportEmails(KafkaTemplate<String, Object> kafka, CustomerMessages messages, @Value("${notification.operations.email:}") String staffEmail) {
        this.kafka = kafka;
        this.messages = messages;
        this.staffEmail = staffEmail;
    }

    /** Made at the start. Without it, the listener finds a new topic only after minutes, and the first emails wait that long. */
    @Configuration(proxyBeanMethods = false)
    static class Topic {
        @Bean
        NewTopic supportEmailTopic() {
            return TopicBuilder.name(TOPIC).partitions(1).build();
        }
    }

    /** After the commit: no email about a message that was not saved. The notice in the app is saved already. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void send(SupportDesk.EmailWanted wanted) {
        kafka.send(TOPIC, wanted.event()).whenComplete((sent, failure) -> {
            if (failure != null) log.error("A support email was not queued: {}", failure.getClass().getSimpleName());
        });
    }

    @KafkaListener(topics = TOPIC, groupId = "notification-service-group")
    public void consume(@Payload Map<String, Object> event) {
        Map<String, Object> payload = KafkaEventEnvelope.payload(event);
        boolean staff = Boolean.TRUE.equals(payload.get("staff"));
        if (staff && staffEmail.isBlank()) return;
        String title = String.valueOf(payload.get("title"));
        String text = String.valueOf(payload.get("text"));
        if (staff) {
            messages.tell(event, null, staffEmail, null, CustomerEmailTemplates.staff(title, text, "Answer it in the admin area, under Support tickets."));
        } else {
            messages.tell(event, String.valueOf(payload.get("userId")), null, null, CustomerEmailTemplates.support(title, text));
        }
    }
}
