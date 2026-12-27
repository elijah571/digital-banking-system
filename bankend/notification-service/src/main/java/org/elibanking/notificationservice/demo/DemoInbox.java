package org.elibanking.notificationservice.demo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * An inbox for made-up customers (the public demo and the Postman tests), because nobody can open their email. It exists only when
 * {@code DEMO_INBOX_ADDRESSES} is set, keeps the last few emails of exactly those addresses, and only in memory. An entry such as
 * {@code @postman.example} means every address of that domain. Their emails are kept here and are never sent.
 *
 * <p>Emails can hold codes and links, so the service refuses to start with this on under the {@code prod} profile.
 */
@RestController
@ConditionalOnExpression("!'${notification.demo-inbox.addresses:}'.isBlank()")
public class DemoInbox {

    static final int KEPT = 5;
    /** Every visitor of the demo can get an address, so the oldest inboxes make room for new ones. */
    static final int INBOXES = 1000;

    public record Email(String subject, String text, Instant at) {
    }

    private final Map<String, Deque<Email>> emails = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Deque<Email>> eldest) {
            return size() > INBOXES;
        }
    };
    private final Set<String> addresses;

    public DemoInbox(@Value("${notification.demo-inbox.addresses}") String addresses, Environment environment) {
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("DEMO_INBOX_ADDRESSES must be empty in production");
        }
        this.addresses = Arrays.stream(addresses.split(",")).map(DemoInbox::normal).collect(Collectors.toUnmodifiableSet());
    }

    /** @return true when the address is a made-up one, so there is nobody to send the email to */
    public boolean keep(String to, String subject, String text) {
        if (!isMadeUp(normal(to))) return false;
        synchronized (emails) {
            Deque<Email> inbox = emails.computeIfAbsent(normal(to), key -> new ArrayDeque<>());
            inbox.addFirst(new Email(subject, text, Instant.now()));
            while (inbox.size() > KEPT) inbox.removeLast();
        }
        return true;
    }

    private boolean isMadeUp(String address) {
        int at = address.indexOf('@');
        return addresses.contains(address) || (at > 0 && addresses.contains(address.substring(at)));
    }

    /** The newest first. An address that is not a demo address has an empty inbox. */
    @GetMapping("/demo/inbox")
    public List<Email> inbox(@RequestParam String to) {
        synchronized (emails) {
            Deque<Email> inbox = emails.get(normal(to));
            return inbox == null ? List.of() : List.copyOf(inbox);
        }
    }

    private static String normal(String address) {
        return address == null ? "" : address.trim().toLowerCase(Locale.ROOT);
    }
}
