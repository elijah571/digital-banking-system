package org.elibanking.notificationservice.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.common.events.KafkaEventEnvelope;
import org.elibanking.notificationservice.notice.Notice;
import org.elibanking.notificationservice.notice.Notice.Kind;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

import java.util.Map;

/** Emails for the auth flows published by auth-service. */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthEmailListener {

    private final CustomerEmailDelivery delivery;
    private final CustomerMessages messages;

    @KafkaListener(topics = "auth.email-verification.requested", groupId = "notification-service-group")
    public void onVerificationRequested(@Payload Map<String, Object> event) {
        Map<String, Object> payload = KafkaEventEnvelope.payload(event);
        CustomerEmailTemplates.Email email = CustomerEmailTemplates.emailVerification(
                str(payload, "fullName"), str(payload, "code"), hours(str(payload, "expiresInMinutes")));
        delivery.send(event, str(payload, "email"), email);
    }

    @KafkaListener(topics = "auth.password-reset.requested", groupId = "notification-service-group")
    public void onPasswordResetRequested(@Payload Map<String, Object> event) {
        Map<String, Object> payload = KafkaEventEnvelope.payload(event);
        String token = str(payload, "token");
        String link = str(payload, "link");
        String expiresIn = hours(str(payload, "expiresInMinutes"));
        CustomerEmailTemplates.Email email = Boolean.TRUE.equals(payload.get("invitation"))
                ? CustomerEmailTemplates.staffInvitation(str(payload, "fullName"), link, token, expiresIn)
                : CustomerEmailTemplates.passwordReset(str(payload, "fullName"), link, token, expiresIn);
        delivery.send(event, str(payload, "email"), email);
    }

    @KafkaListener(topics = "auth.password.changed", groupId = "notification-service-group")
    public void onPasswordChanged(@Payload Map<String, Object> event) {
        Map<String, Object> payload = KafkaEventEnvelope.payload(event);
        CustomerEmailTemplates.Email email = CustomerEmailTemplates.passwordChanged(str(payload, "fullName"));
        messages.tell(event, str(payload, "userId"), str(payload, "email"), new Notice(Kind.SECURITY, "Your password was changed",
                "All your devices were signed out. If this was not you, contact support now."), email);
    }

    /** Only a notice: the person was in the email a moment ago. */
    @KafkaListener(topics = "auth.email.verified", groupId = "notification-service-group")
    public void onEmailVerified(@Payload Map<String, Object> event) {
        Map<String, Object> payload = KafkaEventEnvelope.payload(event);
        messages.tell(event, str(payload, "userId"), null, new Notice(Kind.ACCOUNT, "Welcome to Eli-Pay",
                "Your email is confirmed. Open an account, then set your transfer PIN in Settings."), null);
    }

    private static String hours(String minutes) {
        try {
            long m = Long.parseLong(minutes);
            return m % 60 == 0 ? (m / 60) + " hours" : m + " minutes";
        } catch (NumberFormatException e) {
            return minutes + " minutes";
        }
    }

    private static String str(Map<String, Object> event, String key) {
        Object v = event.get(key);
        return v == null ? "" : v.toString();
    }

}
