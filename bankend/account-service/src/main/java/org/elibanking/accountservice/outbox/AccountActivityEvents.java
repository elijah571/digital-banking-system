package org.elibanking.accountservice.outbox;

import org.elibanking.common.web.RequestIdContext;
import org.springframework.stereotype.Component;

/**
 * Tells the owner what happened to their account. notification-service makes a notice and an email of it. It must run inside of the
 * transaction of the change, so there is a message if and only if the change is real.
 */
@Component
public class AccountActivityEvents {

    static final String TOPIC = "account.activity";

    private final OutboxWriter outbox;

    public AccountActivityEvents(OutboxWriter outbox) {
        this.outbox = outbox;
    }

    /** An account without an owner has nobody to tell. {@code accountNumber}, {@code amount} and {@code reason} may be null. */
    public void record(String action, String ownerId, String accountNumber, String amount, String reason) {
        if (ownerId == null || ownerId.isBlank()) return;
        outbox.append(TOPIC, "account.activity", "owner:" + ownerId, RequestIdContext.current().orElse(null), "{\"userId\":" + JsonStrings.quote(ownerId)
                + ",\"action\":" + JsonStrings.quote(action) + ",\"accountNumber\":" + text(accountNumber) + ",\"amount\":" + text(amount)
                + ",\"reason\":" + text(reason) + "}");
    }

    private static String text(String value) {
        return value == null ? "null" : JsonStrings.quote(value);
    }
}
