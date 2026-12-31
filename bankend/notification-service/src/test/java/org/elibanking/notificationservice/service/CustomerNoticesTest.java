package org.elibanking.notificationservice.service;

import org.elibanking.notificationservice.client.AuthRecipientClient;
import org.elibanking.notificationservice.client.AuthRecipientClient.Recipient;
import org.elibanking.notificationservice.notice.Notice;
import org.elibanking.notificationservice.notice.NoticeStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** What each event becomes: a notice for the bell, and an email. */
class CustomerNoticesTest {

    record Told(String eventId, String who, String title, String text) {
    }

    private final NoticeStore store = mock(NoticeStore.class);
    private final CustomerEmailDelivery delivery = mock(CustomerEmailDelivery.class);
    private final AuthRecipientClient recipients = mock(AuthRecipientClient.class);
    private final CustomerMessages messages = new CustomerMessages(store, delivery, recipients);
    private final NotificationService service = new NotificationService(messages, delivery, recipients);
    private final List<Told> notices = new ArrayList<>();
    private final List<Told> emails = new ArrayList<>();

    @BeforeEach
    void listen() {
        ReflectionTestUtils.setField(service, "operationsEmail", "ops@bank.example");
        when(recipients.get(anyString())).thenAnswer(call -> new Recipient(call.getArgument(0) + "@gmail.com", "Name"));
        doAnswer(call -> {
            Notice notice = call.getArgument(2);
            return notices.add(new Told(call.getArgument(0), call.getArgument(1), notice.title(), notice.message()));
        }).when(store).save(anyString(), anyString(), any());
        doAnswer(call -> {
            Map<String, Object> event = call.getArgument(0);
            CustomerEmailTemplates.Email email = call.getArgument(2);
            return emails.add(new Told(String.valueOf(event.get("eventId")), call.getArgument(1), email.subject(), email.plainText()));
        }).when(delivery).send(any(), anyString(), any());
    }

    @Test
    void bothPeopleHearAboutATransfer() {
        service.consumeTransactionCompleted(event("userId", "ada", "receiverUserId", "bola", "senderAccountNumber", "1000001111",
                "receiverAccountNumber", "2000002222", "amount", "5000.00", "description", "Lunch", "transactionId", "tx-1"));

        assertEquals(List.of(new Told("evt-1", "ada", "You sent ₦5,000.00", "To account •••• 2222. Lunch"),
                new Told("evt-1:receiver", "bola", "You received ₦5,000.00", "From account •••• 1111. Lunch")), notices);
        assertEquals(List.of("ada@gmail.com", "bola@gmail.com"), emails.stream().map(Told::who).toList());
        assertEquals(2, emails.stream().map(Told::eventId).distinct().count(), "the second email must not look like a repeat of the first");
        assertFalse(emails.getLast().text().contains("1000001111"), "the receiver sees only the end of the account number");
    }

    @Test
    void aFraudAlertGoesToTheCustomerAndToTheStaff() {
        service.consumeFraudDetected(event("userId", "ada", "accountNumber", "1000001111", "amount", "700000.00", "transactionId", "tx-1",
                "reason", "Wrong code"));

        assertEquals("Security alert: your account is blocked", notices.getFirst().title());
        assertTrue(notices.getFirst().text().contains("₦700,000.00"));
        assertEquals(List.of("ada@gmail.com", "ops@bank.example"), emails.stream().map(Told::who).toList());
        assertTrue(emails.getFirst().text().contains("₦700,000.00"));
    }

    @Test
    void theCodeOfAnUnusualTransferIsNeverInTheNotice() {
        service.consumeOtp(event("userId", "ada", "otp", "583019", "amount", "700000.00", "transactionId", "tx-1"));

        assertEquals("Unusual transfer: confirm it is you", notices.getFirst().title());
        assertFalse(notices.getFirst().text().contains("583019"));
        assertTrue(emails.getFirst().text().contains("583019"));
        assertEquals("Security alert: confirm your transfer", emails.getFirst().title());
    }

    @Test
    void aPinCodeMakesNoNotice() {
        service.consumeOtp(event("userId", "ada", "otp", "583019", "purpose", "PIN_CHANGE"));
        assertTrue(notices.isEmpty());
        assertEquals(1, emails.size());
    }

    @ParameterizedTest
    @CsvSource({"REQUESTED, 1, 0", "PENDING_APPROVAL, 1, 1", "COMPLETED, 1, 1", "FAILED, 1, 1", "REJECTED, 1, 1", "REVERSED, 1, 1",
            "PROCESSING, 0, 0", "AMBIGUOUS, 0, 0"})
    void aPayoutTellsOnlyWhatMatters(String state, int noticeCount, int emailCount) {
        service.consumePayoutUpdate(event("userId", "ada", "to", state, "type", "EXTERNAL_TRANSFER", "amount", "2000.00", "payoutId", "7",
                "accountNumber", "1000001111", "destinationAccountNumber", "3000003333", "destinationAccountName", "Chidi Eze"));

        assertEquals(noticeCount, notices.size());
        assertEquals(emailCount, emails.size());
        notices.forEach(notice -> assertTrue(notice.title().contains("bank transfer"), notice.title()));
    }

    @Test
    void depositsRefundsAndFailuresAreTold() {
        service.consumeDepositCompleted(event("userId", "ada", "accountNumber", "1000001111", "amount", "20000.00"));
        service.consumeDepositFailed(event("userId", "ada", "accountNumber", "1000001111", "amount", "20000.00", "reason", "card declined"));
        service.consumeTransactionRefunded(event("userId", "ada", "amount", "700000.00", "reason", "The code expired"));
        service.consumeTransactionFailed(event("userId", "ada", "amount", "10.00", "receiverAccountNumber", "2000002222"));

        assertEquals(List.of("You added ₦20,000.00", "Your card deposit needs attention", "₦700,000.00 came back to you", "Your transfer failed"),
                notices.stream().map(Told::title).toList());
        assertEquals(4, emails.size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"OPENED", "FROZEN_BY_CUSTOMER", "BLOCKED", "UNBLOCKED", "CREDITED", "DEBITED", "CARD_REVERSED",
            "CARD_REVERSAL_GIVEN_BACK", "CARD_DEBT_PAID", "IDENTITY_PENDING_REVIEW",
            "IDENTITY_VERIFIED", "IDENTITY_REJECTED", "UPGRADE_PENDING_REVIEW", "UPGRADE_VERIFIED", "UPGRADE_REJECTED"})
    void everyAccountActionIsTold(String action) {
        new AccountActivityListener(messages).consume(event("userId", "ada", "action", action, "accountNumber", "1000001111", "amount", "5000.00"));
        assertEquals(1, notices.size());
        assertEquals("ada@gmail.com", emails.getFirst().who());
        assertFalse(emails.getFirst().text().contains("1000001111"));
    }

    @Test
    void aNewActionThatThisVersionDoesNotKnowIsSkipped() {
        new AccountActivityListener(messages).consume(event("userId", "ada", "action", "SOMETHING_NEW"));
        assertTrue(notices.isEmpty() && emails.isEmpty());
    }

    private static Map<String, Object> event(String... values) {
        Map<String, Object> payload = new HashMap<>();
        for (int i = 0; i < values.length; i += 2) payload.put(values[i], values[i + 1]);
        return Map.of("eventId", "evt-1", "payload", payload);
    }
}
