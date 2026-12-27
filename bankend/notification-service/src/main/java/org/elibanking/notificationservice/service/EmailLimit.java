package org.elibanking.notificationservice.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * On a public site anybody can type the email of somebody else. This stops a flood of messages to one person, and keeps the mailbox that
 * sends them under the daily limit of its provider. Zero means no limit, which is the default. The counts are only in memory.
 */
@Component
public class EmailLimit {

    static final Duration HOUR = Duration.ofHours(1);
    static final Duration DAY = Duration.ofDays(1);

    private final int perAddressPerHour;
    private final int perDay;
    private final Clock clock;
    private final Map<String, Deque<Instant>> byAddress = new HashMap<>();
    private final Deque<Instant> all = new ArrayDeque<>();

    @Autowired
    public EmailLimit(@Value("${notification.mail.max-per-address-per-hour:0}") int perAddressPerHour,
                      @Value("${notification.mail.max-per-day:0}") int perDay) {
        this(perAddressPerHour, perDay, Clock.systemUTC());
    }

    EmailLimit(int perAddressPerHour, int perDay, Clock clock) {
        this.perAddressPerHour = perAddressPerHour;
        this.perDay = perDay;
        this.clock = clock;
    }

    /** Counts this email. @return false when it must not be sent */
    public synchronized boolean allows(String to) {
        Instant now = clock.instant();
        forget(all, now.minus(DAY));
        byAddress.values().removeIf(sent -> {
            forget(sent, now.minus(HOUR));
            return sent.isEmpty();
        });
        if (perDay > 0 && all.size() >= perDay) return false;
        String address = to == null ? "" : to.trim().toLowerCase(Locale.ROOT);
        Deque<Instant> sent = byAddress.computeIfAbsent(address, key -> new ArrayDeque<>());
        if (perAddressPerHour > 0 && sent.size() >= perAddressPerHour) return false;
        if (perAddressPerHour > 0) sent.add(now);
        if (perDay > 0) all.add(now);
        return true;
    }

    private static void forget(Deque<Instant> times, Instant before) {
        while (!times.isEmpty() && !times.peekFirst().isAfter(before)) times.removeFirst();
    }
}
