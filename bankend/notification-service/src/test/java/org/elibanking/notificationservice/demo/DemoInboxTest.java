package org.elibanking.notificationservice.demo;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The demo inbox shows only the made-up customers, and it is never on by accident. */
class DemoInboxTest {

    private final ApplicationContextRunner app = new ApplicationContextRunner().withUserConfiguration(DemoInbox.class);

    @Test
    void itIsOffWithoutAddresses() {
        app.run(context -> assertFalse(context.containsBean("demoInbox")));
        app.withPropertyValues("notification.demo-inbox.addresses=").run(context -> assertFalse(context.containsBean("demoInbox")));
    }

    @Test
    void itKeepsTheNewestEmailsOfDemoAddressesOnly() {
        app.withPropertyValues("notification.demo-inbox.addresses=ada@demo.example,bola@demo.example").run(context -> {
            DemoInbox inbox = context.getBean(DemoInbox.class);
            for (int i = 1; i <= 7; i++) inbox.keep("Ada@demo.example", "Email " + i, "text");
            inbox.keep("real.person@gmail.com", "Your code", "123456");

            assertEquals(List.of("Email 7", "Email 6", "Email 5", "Email 4", "Email 3"),
                    inbox.inbox("ada@demo.example").stream().map(DemoInbox.Email::subject).toList());
            assertTrue(inbox.inbox("bola@demo.example").isEmpty());
            assertTrue(inbox.inbox("real.person@gmail.com").isEmpty());
        });
    }

    @Test
    void aWholeMadeUpDomainCanBeListed() {
        app.withPropertyValues("notification.demo-inbox.addresses=@postman.example").run(context -> {
            DemoInbox inbox = context.getBean(DemoInbox.class);
            assertTrue(inbox.keep("ada.1@postman.example", "Hello", "text"), "kept, so it is not sent");
            assertFalse(inbox.keep("ada@notpostman.example", "Hello", "text"));
            assertFalse(inbox.keep("ada@mail.postman.example", "Hello", "text"));
            assertEquals(1, inbox.inbox("ada.1@postman.example").size());
        });
    }

    @Test
    void theOldestInboxesMakeRoom() {
        app.withPropertyValues("notification.demo-inbox.addresses=@visitor.example").run(context -> {
            DemoInbox inbox = context.getBean(DemoInbox.class);
            for (int i = 0; i <= DemoInbox.INBOXES; i++) inbox.keep(i + "@visitor.example", "Hello", "text");
            assertTrue(inbox.inbox("0@visitor.example").isEmpty());
            assertEquals(1, inbox.inbox(DemoInbox.INBOXES + "@visitor.example").size());
        });
    }

    @Test
    void productionRefusesToStartWithIt() {
        app.withPropertyValues("notification.demo-inbox.addresses=ada@demo.example", "spring.profiles.active=prod")
                .run(context -> assertNotNull(context.getStartupFailure()));
    }
}
