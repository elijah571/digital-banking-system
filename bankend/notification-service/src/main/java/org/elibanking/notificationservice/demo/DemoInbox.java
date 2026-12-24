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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * An inbox for the made-up customers of the public demo, because nobody can open their email. It exists only when
 * {@code DEMO_INBOX_ADDRESSES} is set, keeps the last few emails of exactly those addresses, and only in memory.
 *
 * <p>Emails can hold codes and links, so the service refuses to start with this on under the {@code prod} profile.
 */
@RestController
@ConditionalOnExpression("!'${notification.demo-inbox.addresses:}'.isBlank()")
public class DemoInbox {

    static final int KEPT = 5;

    public record Email(String subject, String text, Instant at) {
    }

    private final Map<String, Deque<Email>> emails = new ConcurrentHashMap<>();
    private final Set<String> addresses;

    public DemoInbox(@Value("${notification.demo-inbox.addresses}") String addresses, Environment environment) {
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("DEMO_INBOX_ADDRESSES must be empty in production");
        }
        this.addresses = Arrays.stream(addresses.split(",")).map(DemoInbox::normal).collect(Collectors.toUnmodifiableSet());
    }

    public void keep(String to, String subject, String text) {
        if (!addresses.contains(normal(to))) return;
        Deque<Email> inbox = emails.computeIfAbsent(normal(to), key -> new ArrayDeque<>());
        synchronized (inbox) {
            inbox.addFirst(new Email(subject, text, Instant.now()));
            while (inbox.size() > KEPT) inbox.removeLast();
        }
    }

    /** The newest first. An address that is not a demo address has an empty inbox. */
    @GetMapping("/demo/inbox")
    public List<Email> inbox(@RequestParam String to) {
        Deque<Email> inbox = emails.get(normal(to));
        if (inbox == null) return List.of();
        synchronized (inbox) {
            return List.copyOf(inbox);
        }
    }

    private static String normal(String address) {
        return address == null ? "" : address.trim().toLowerCase(Locale.ROOT);
    }
}
