package org.elibanking.notificationservice.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.notificationservice.client.AuthRecipientClient;
import org.elibanking.notificationservice.client.AuthRecipientClient.Recipient;
import org.elibanking.notificationservice.notice.Notice;
import org.elibanking.notificationservice.notice.NoticeStore;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Tells one person about one event: a notice in the website and the app, and an email. The notice is saved first, so it is there also
 * when the mail server is down. Then the event is tried again, and the notice is not saved twice.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CustomerMessages {

    private final NoticeStore notices;
    private final CustomerEmailDelivery emails;
    private final AuthRecipientClient recipients;

    /** @param notice or null for only an email; @param email or null for only a notice */
    public void tell(Map<String, Object> event, String userId, String emailAddress, Notice notice, CustomerEmailTemplates.Email email) {
        if (notice != null && !blank(userId)) notices.save(eventId(event), userId, notice);
        if (email == null) return;
        String to = emailAddress;
        if (blank(to) && !blank(userId)) {
            Recipient recipient = recipients.get(userId);
            if (recipient != null) to = recipient.email();
        }
        if (blank(to)) {
            log.warn("Customer email skipped: no recipient identity for event {}", event.getOrDefault("eventId", "legacy"));
            return;
        }
        emails.send(event, to, email);
    }

    /** One event can be for two people. Each gets an own id, or the second email looks like a repeat of the first. */
    public static Map<String, Object> copyFor(String who, Map<String, Object> event) {
        Map<String, Object> copy = new LinkedHashMap<>(event);
        if (event.get("eventId") != null) copy.put("eventId", event.get("eventId") + ":" + who);
        return copy;
    }

    private static String eventId(Map<String, Object> event) {
        Object id = event.get("eventId");
        return id == null || id.toString().isBlank() ? UUID.randomUUID().toString() : id.toString();
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }
}
