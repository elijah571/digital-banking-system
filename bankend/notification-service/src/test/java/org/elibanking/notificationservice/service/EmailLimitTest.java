package org.elibanking.notificationservice.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailLimitTest {

    private final Clock clock = mock(Clock.class);

    @Test
    void oneAddressGetsOnlyAFewEmailsAnHour() {
        at(0);
        EmailLimit limit = new EmailLimit(2, 0, clock);

        assertTrue(limit.allows("person@gmail.com"));
        assertTrue(limit.allows(" Person@Gmail.com"));
        assertFalse(limit.allows("person@gmail.com"));
        assertTrue(limit.allows("other@gmail.com"));
        at(60);
        assertTrue(limit.allows("person@gmail.com"));
    }

    @Test
    void allAddressesTogetherHaveADailyLimit() {
        at(0);
        EmailLimit limit = new EmailLimit(0, 2, clock);

        assertTrue(limit.allows("a@gmail.com"));
        assertTrue(limit.allows("b@gmail.com"));
        assertFalse(limit.allows("c@gmail.com"));
        at(24 * 60);
        assertTrue(limit.allows("c@gmail.com"));
    }

    @Test
    void zeroMeansNoLimit() {
        at(0);
        EmailLimit limit = new EmailLimit(0, 0, clock);
        for (int i = 0; i < 1000; i++) assertTrue(limit.allows("person@gmail.com"));
    }

    @Test
    void anEmailOverTheLimitIsNotSent() {
        ObjectProvider<JavaMailSender> smtp = mock();
        at(0);
        EmailLimit used = new EmailLimit(1, 0, clock);
        used.allows("person@gmail.com");
        EmailSender sender = new EmailSender(smtp, "user", "password", "from@example.test", false, false);
        sender.setLimit(used);

        sender.send("person@gmail.com", "Hello", "<p>Hello</p>", "Hello");

        verify(smtp, never()).getObject();
    }

    private void at(int minutes) {
        when(clock.instant()).thenReturn(Instant.parse("2026-01-01T00:00:00Z").plus(Duration.ofMinutes(minutes)));
    }
}
