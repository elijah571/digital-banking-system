package org.elibanking.notificationservice.support;

import org.elibanking.common.events.KafkaEventEnvelope;
import org.elibanking.notificationservice.client.AuthRecipientClient;
import org.elibanking.notificationservice.client.AuthRecipientClient.Recipient;
import org.elibanking.notificationservice.service.CustomerEmailTemplates;
import org.elibanking.notificationservice.service.CustomerMessages;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.util.Map;

/** Tells the staff mailbox ({@code OPS_ALERT_EMAIL}) that somebody sent identity papers. The email never has anything from the papers. */
@Component
public class PapersWaitingEmail {

    private final CustomerMessages messages;
    private final AuthRecipientClient recipients;
    private final SupportDesk desk;
    private final String staffEmail;

    public PapersWaitingEmail(CustomerMessages messages, AuthRecipientClient recipients, SupportDesk desk,
                              @Value("${notification.operations.email:}") String staffEmail) {
        this.messages = messages;
        this.recipients = recipients;
        this.desk = desk;
        this.staffEmail = staffEmail;
    }

    /** Its own group, because AccountActivityListener reads this topic too. "latest": the applications of long ago send no email. */
    @KafkaListener(topics = "account.activity", groupId = "notification-service-staff", properties = "auto.offset.reset=latest")
    public void consume(@Payload Map<String, Object> event) {
        Map<String, Object> payload = KafkaEventEnvelope.payload(event);
        String action = String.valueOf(payload.get("action"));
        if (staffEmail.isBlank() || !action.endsWith("_PENDING_REVIEW")) return;
        Recipient customer = recipients.get(String.valueOf(payload.get("userId")));
        if (customer == null || desk.isShared(customer.email())) return;   // the made-up customers of the demo
        messages.tell(CustomerMessages.copyFor("staff", event), null, staffEmail, null, CustomerEmailTemplates.staff("A customer sent identity papers",
                customer.email() + (action.startsWith("UPGRADE") ? " asks for an account upgrade." : " asks for an identity check."),
                "Check them in the admin area, under KYC review."));
    }
}
