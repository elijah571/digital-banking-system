package org.elibanking.notificationservice.service;

import lombok.RequiredArgsConstructor;
import org.elibanking.common.events.KafkaEventEnvelope;
import org.elibanking.notificationservice.notice.Notice;
import org.elibanking.notificationservice.notice.Notice.Kind;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

import java.util.Map;

/** What happens to the account itself: opened, frozen, opened again, checked, or changed by the staff. From account-service. */
@Service
@RequiredArgsConstructor
public class AccountActivityListener {

    private final CustomerMessages messages;

    @KafkaListener(topics = "account.activity", groupId = "notification-service-group")
    public void consume(@Payload Map<String, Object> event) {
        Map<String, Object> p = KafkaEventEnvelope.payload(event);
        Notice notice = notice(text(p, "action"), Notice.account(text(p, "accountNumber")), Notice.money(text(p, "amount"), "NGN"), text(p, "reason"));
        if (notice == null) return;
        messages.tell(event, text(p, "userId"), null, notice, CustomerEmailTemplates.notice(notice.title(), notice.message(), notice.kind() == Kind.SECURITY));
    }

    private static Notice notice(String action, String account, String amount, String reason) {
        String why = reason.isBlank() ? "" : " Reason: " + reason;
        return switch (action) {
            case "OPENED" -> new Notice(Kind.ACCOUNT, "Your new account is open", "Account " + account + " is ready to use."
                    + (amount.isBlank() || amount.equals("₦0.00") ? "" : " Opening deposit: " + amount + "."));
            case "FROZEN_BY_CUSTOMER" -> new Notice(Kind.SECURITY, "You froze your account", "No money can leave account " + account
                    + ". To open it again, contact support.");
            case "BLOCKED" -> new Notice(Kind.SECURITY, "Your account is blocked", "Our staff blocked account " + account
                    + " to protect it. Contact support for help.");
            case "UNBLOCKED" -> new Notice(Kind.SECURITY, "Your account is open again", "You can use account " + account + " again.");
            case "CREDITED" -> new Notice(Kind.MONEY_IN, "Money added by the bank", amount + " was added to account " + account + "." + why);
            case "DEBITED" -> new Notice(Kind.MONEY_OUT, "Money taken by the bank", amount + " was taken from account " + account + "." + why);
            // The "reason" of these is what the customer still owes.
            case "CARD_REVERSED" -> new Notice(Kind.MONEY_OUT, "A card payment was taken back", "The card's bank took back " + amount
                    + " that was added to account " + account + "." + (reason.isBlank() ? "" : " The account did not have enough money. "
                    + Notice.money(reason, "NGN") + " is still to be paid, and the account is blocked. Contact support."));
            case "CARD_REVERSAL_GIVEN_BACK" -> new Notice(Kind.MONEY_IN, "A card payment came back", "The card's bank returned the payment. "
                    + amount + " is in account " + account + " again.");
            case "CARD_DEBT_PAID" -> new Notice(Kind.MONEY_OUT, "You paid for a returned card payment", amount + " was taken from account "
                    + account + "." + (reason.isBlank() ? " Nothing more is owed." : " " + Notice.money(reason, "NGN") + " is still to be paid."));
            case "IDENTITY_PENDING_REVIEW" -> new Notice(Kind.ACCOUNT, "We got your identity papers", "Our staff will check them. We will tell you the result.");
            case "IDENTITY_VERIFIED" -> new Notice(Kind.ACCOUNT, "Your identity is verified", "Thank you. Nothing more to do.");
            case "IDENTITY_REJECTED" -> new Notice(Kind.ACCOUNT, "We could not verify your identity", "Please send your papers again." + why);
            case "UPGRADE_PENDING_REVIEW" -> new Notice(Kind.ACCOUNT, "We got your upgrade request", "Our staff will check it. We will tell you the result.");
            case "UPGRADE_VERIFIED" -> new Notice(Kind.ACCOUNT, "Your account is upgraded", "You now have higher limits.");
            case "UPGRADE_REJECTED" -> new Notice(Kind.ACCOUNT, "Your upgrade was not approved", "Please check your papers and try again." + why);
            default -> null;
        };
    }

    private static String text(Map<String, Object> values, String key) {
        Object value = values.get(key);
        return value == null ? "" : value.toString();
    }
}
