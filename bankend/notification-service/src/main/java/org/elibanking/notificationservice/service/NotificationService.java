package org.elibanking.notificationservice.service;

import lombok.RequiredArgsConstructor;
import org.elibanking.common.events.KafkaEventEnvelope;
import org.elibanking.notificationservice.client.AuthRecipientClient;
import org.elibanking.notificationservice.client.AuthRecipientClient.Recipient;
import org.elibanking.notificationservice.notice.Notice;
import org.elibanking.notificationservice.notice.Notice.Kind;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Customer notices and mail for transfers, deposits, payouts and security events. */
@Service
@RequiredArgsConstructor
public class NotificationService {

    /** A payout passes many states. Only these change something for the customer, so only these send an email. */
    private static final Set<String> PAYOUT_EMAILS =
            Set.of("PENDING_APPROVAL", "COMPLETED", "FAILED", "REJECTED", "CANCELLED", "EXPIRED", "REVERSED");

    private final CustomerMessages messages;
    private final CustomerEmailDelivery emails;
    private final AuthRecipientClient recipients;
    @Value("${notification.operations.email:}")
    private String operationsEmail;

    @KafkaListener(topics = {"transaction.otp.generated", "notification.otp"}, groupId = "notification-service-group")
    public void consumeOtp(@Payload Map<String, Object> event) {
        Map<String, Object> p = KafkaEventEnvelope.payload(event);
        // The code is only in the email, never in the notice.
        if ("PIN_CHANGE".equals(p.get("purpose"))) {
            messages.tell(event, value(p, "userId"), value(p, "email"), null,
                    CustomerEmailTemplates.otp(fullName(event, p), value(p, "otp"), "change your transfer PIN", "5 minutes"));
            return;
        }
        String amount = Notice.money(value(p, "amount"), "NGN");
        messages.tell(event, value(p, "userId"), value(p, "email"),
                new Notice(Kind.SECURITY, "Unusual transfer: confirm it is you", (amount.isBlank() ? "A transfer" : "Your transfer of " + amount)
                        + " is waiting. We sent a code to your email. Enter it within 5 minutes, or the money comes back to you."),
                CustomerEmailTemplates.unusualTransfer(fullName(event, p), value(p, "otp"), amount, "5 minutes"));
    }

    @KafkaListener(topics = "transaction.completed", groupId = "notification-service-group")
    public void consumeTransactionCompleted(@Payload Map<String, Object> event) {
        Map<String, Object> p = KafkaEventEnvelope.payload(event);
        String currency = value(p, "currency", "NGN");
        String amount = Notice.money(value(p, "amount"), currency);
        String from = value(p, "senderAccountNumber");
        String to = value(p, "receiverAccountNumber");
        String note = value(p, "description");
        messages.tell(event, value(p, "userId"), value(p, "email"),
                new Notice(Kind.MONEY_OUT, "You sent " + amount, "To account " + Notice.account(to) + "." + (note.isBlank() ? "" : " " + note)),
                CustomerEmailTemplates.transfer("successful", value(p, "amount"), currency, from, to, value(p, "transactionId"),
                        "Your transfer was completed."));

        String receiver = value(p, "receiverUserId");
        if (receiver.isBlank()) return;
        messages.tell(CustomerMessages.copyFor("receiver", event), receiver, null,
                new Notice(Kind.MONEY_IN, "You received " + amount, "From account " + Notice.account(from) + "." + (note.isBlank() ? "" : " " + note)),
                CustomerEmailTemplates.moneyReceived(value(p, "amount"), currency, to, from, value(p, "transactionId"), note));
    }

    @KafkaListener(topics = "transaction.refunded", groupId = "notification-service-group")
    public void consumeTransactionRefunded(@Payload Map<String, Object> event) {
        Map<String, Object> p = KafkaEventEnvelope.payload(event);
        String amount = Notice.money(value(p, "amount"), value(p, "currency", "NGN"));
        messages.tell(event, value(p, "userId"), value(p, "email"),
                new Notice(Kind.MONEY_IN, amount + " came back to you", "The transfer did not go through. " + value(p, "reason")),
                CustomerEmailTemplates.transfer("refunded", value(p, "amount"), value(p, "currency", "NGN"), value(p, "senderAccountNumber"),
                        "", value(p, "transactionId"), value(p, "reason")));
    }

    @KafkaListener(topics = "transaction.failed", groupId = "notification-service-group")
    public void consumeTransactionFailed(@Payload Map<String, Object> event) {
        Map<String, Object> p = KafkaEventEnvelope.payload(event);
        String amount = Notice.money(value(p, "amount"), value(p, "currency", "NGN"));
        String to = value(p, "receiverAccountNumber");
        messages.tell(event, value(p, "userId"), value(p, "email"),
                new Notice(Kind.ACCOUNT, "Your transfer failed", amount + " to account " + Notice.account(to) + " was not sent. No money left your account."),
                CustomerEmailTemplates.transfer("failed", value(p, "amount"), value(p, "currency", "NGN"), value(p, "senderAccountNumber"),
                        to, value(p, "transactionId"), "No money left your account."));
    }

    @KafkaListener(topics = "fraud.detected", groupId = "notification-service-group")
    public void consumeFraudDetected(@Payload Map<String, Object> event) {
        Map<String, Object> p = KafkaEventEnvelope.payload(event);
        String amount = Notice.money(value(p, "amount"), "NGN");
        CustomerEmailTemplates.Email email = CustomerEmailTemplates.fraudAlert(value(p, "accountNumber"),
                amount, value(p, "transactionId"), value(p, "reason"));
        messages.tell(event, value(p, "userId"), value(p, "email"),
                new Notice(Kind.SECURITY, "Security alert: your account is blocked", "We stopped a transfer" + (amount.isBlank() ? "" : " of " + amount)
                        + " and blocked account " + Notice.account(value(p, "accountNumber")) + " to protect your money. Contact support to open it again."),
                email);
        if (!operationsEmail.isBlank()) emails.send(CustomerMessages.copyFor("operations", event), operationsEmail, email);
    }

    @KafkaListener(topics = "payment.completed", groupId = "notification-service-group")
    public void consumePaymentCompleted(@Payload Map<String, Object> event) {
        payment(event, true);
    }

    @KafkaListener(topics = "payment.failed", groupId = "notification-service-group")
    public void consumePaymentFailed(@Payload Map<String, Object> event) {
        payment(event, false);
    }

    @KafkaListener(topics = "wallet.deposit.completed", groupId = "notification-service-group")
    public void consumeDepositCompleted(@Payload Map<String, Object> event) {
        deposit(event, true);
    }

    @KafkaListener(topics = {"wallet.deposit.failed", "wallet.deposit.alert"}, groupId = "notification-service-group")
    public void consumeDepositFailed(@Payload Map<String, Object> event) {
        deposit(event, false);
    }

    @KafkaListener(topics = {
            "wallet.payout.requested", "wallet.payout.pending_approval", "wallet.payout.completed", "wallet.payout.failed",
            "wallet.payout.rejected", "wallet.payout.cancelled", "wallet.payout.expired", "wallet.payout.reversed"
    }, groupId = "notification-service-group")
    public void consumePayoutUpdate(@Payload Map<String, Object> event) {
        Map<String, Object> p = KafkaEventEnvelope.payload(event);
        String state = value(p, "to", value(event, "type", "updated").replace("wallet.payout.", "")).toUpperCase(Locale.ROOT);
        boolean transfer = "EXTERNAL_TRANSFER".equals(value(p, "type"));
        String currency = value(p, "currency", "NGN");
        CustomerEmailTemplates.Email email = null;
        if (PAYOUT_EMAILS.contains(state)) {
            String status = state.toLowerCase(Locale.ROOT).replace('_', ' ');
            String destination = value(p, "destinationAccountName", value(p, "destinationAccountNumber"));
            email = transfer
                    ? CustomerEmailTemplates.transfer(status, value(p, "amount"), currency, value(p, "accountNumber"), destination,
                    value(p, "payoutId"), value(p, "reason"))
                    : CustomerEmailTemplates.withdrawal(status, value(p, "amount"), currency, value(p, "accountNumber"), destination,
                    value(p, "payoutId"), value(p, "reason"));
        }
        messages.tell(event, value(p, "userId"), value(p, "email"), payoutNotice(state, transfer ? "transfer" : "withdrawal",
                Notice.money(value(p, "amount"), currency), value(p, "destinationAccountName") + " " + Notice.account(value(p, "destinationAccountNumber")),
                value(p, "reason")), email);
    }

    private static Notice payoutNotice(String state, String what, String amount, String destination, String reason) {
        String why = reason.isBlank() ? "" : " Reason: " + reason;
        return switch (state) {
            case "REQUESTED" -> new Notice(Kind.MONEY_OUT, "Your bank " + what + " started", amount + " to " + destination + ". We will tell you when it arrives.");
            case "PENDING_APPROVAL" -> new Notice(Kind.MONEY_OUT, "Your bank " + what + " is being checked", "Our staff check large payments first. "
                    + amount + " to " + destination + ".");
            case "COMPLETED" -> new Notice(Kind.MONEY_OUT, "Your bank " + what + " arrived", amount + " to " + destination + ".");
            case "FAILED", "REJECTED", "CANCELLED", "EXPIRED", "REVERSED" -> new Notice(Kind.MONEY_IN, "Your bank " + what + " was "
                    + (state.equals("FAILED") ? "not possible" : state.toLowerCase(Locale.ROOT)), amount + " comes back to your account." + why);
            default -> null;
        };
    }

    private void payment(Map<String, Object> event, boolean successful) {
        Map<String, Object> p = KafkaEventEnvelope.payload(event);
        String amount = Notice.money(value(p, "amount"), value(p, "currency", "NGN"));
        messages.tell(event, value(p, "userId"), value(p, "email"),
                new Notice(Kind.MONEY_OUT, successful ? "Payment successful" : "Payment not completed", amount + "."),
                CustomerEmailTemplates.payment(successful ? "successful" : "failed", value(p, "amount"), value(p, "currency", "NGN"),
                        value(p, "stripePaymentId", value(p, "reference")), value(p, "reason")));
    }

    private void deposit(Map<String, Object> event, boolean successful) {
        Map<String, Object> p = KafkaEventEnvelope.payload(event);
        String amount = Notice.money(value(p, "amount"), value(p, "currency", "NGN"));
        String account = Notice.account(value(p, "accountNumber"));
        messages.tell(event, value(p, "userId"), value(p, "email"),
                successful ? new Notice(Kind.MONEY_IN, "You added " + amount, "Your card deposit is in account " + account + ".")
                        : new Notice(Kind.ACCOUNT, "Your card deposit needs attention", amount + " for account " + account + ". " + value(p, "reason")),
                CustomerEmailTemplates.deposit(successful ? "successful" : "failed", value(p, "amount"), value(p, "currency", "NGN"),
                        value(p, "accountNumber"), value(p, "depositId"), value(p, "reason")));
    }

    private String fullName(Map<String, Object> event, Map<String, Object> payload) {
        String name = value(payload, "fullName", value(event, "fullName"));
        if (!name.isBlank()) return name;
        String userId = value(payload, "userId");
        if (userId.isBlank()) return "there";
        Recipient recipient = recipients.get(userId);
        return recipient == null || recipient.fullName() == null ? "there" : recipient.fullName();
    }

    private static String value(Map<String, Object> values, String key) {
        Object value = values.get(key);
        return value == null ? "" : value.toString();
    }

    private static String value(Map<String, Object> values, String key, String fallback) {
        String value = value(values, key);
        return value.isBlank() ? fallback : value;
    }
}
