package org.elibanking.walletservice.deposit;

import lombok.extern.slf4j.Slf4j;
import org.elibanking.common.web.RequestIdContext;
import org.elibanking.walletservice.client.AccountServiceClient;
import org.elibanking.walletservice.client.AccountServiceClient.LedgerLine;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;

/**
 * A chargeback or a refund of a card deposit. Stripe has taken the money out of our balance, so it must also leave the customer's
 * account. This class finds the deposit. account-service moves the money, because only the ledger knows, under a lock, how much is left.
 * <ul>
 *   <li>The customer gives back what the deposit gave: at most the amount of the deposit. The rest was a surplus, and it is in suspense.</li>
 *   <li>A deposit that was never credited has its money in suspense, so it goes back from there.</li>
 *   <li>A payment that we do not know, or one in another currency, is kept for a person.</li>
 * </ul>
 * A failure is thrown, so the event is tried again. The Stripe id of the dispute or refund is the key of each posting.
 */
@Slf4j
@Service
public class CardReversalService {

    static final String TOPIC = "payment.card.reversal";
    static final String CONSUMER = "wallet-card-reversal";

    private final DepositRepository deposits;
    private final AccountServiceClient accounts;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public CardReversalService(DepositRepository deposits, AccountServiceClient accounts, JdbcTemplate jdbc, ObjectMapper mapper) {
        this.deposits = deposits;
        this.accounts = accounts;
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @KafkaListener(topics = TOPIC, groupId = "wallet-service-group")
    @Transactional
    public void apply(String message) {
        JsonNode event = mapper.readTree(message);
        RequestIdContext.withId(event.path("correlationId").asString(null), () -> applyEvent(message, event));
    }

    private void applyEvent(String message, JsonNode event) {
        String eventId = event.path("eventId").asString("");
        JsonNode body = event.path("payload");
        String reference = body.path("reference").asString("");
        if (eventId.isEmpty() || reference.isEmpty()) {
            throw new IllegalArgumentException("card reversal without an event id or a reference");
        }
        try {
            jdbc.update("INSERT INTO wallet_processed_event (consumer, event_id) VALUES (?, ?)", CONSUMER, eventId);
        } catch (DuplicateKeyException alreadyApplied) {
            log.info("Card reversal event {} was already applied; nothing to do", eventId);
            return;
        }
        BigDecimal amount = new BigDecimal(body.path("amount").asString());
        String currency = body.path("currency").asString("");
        boolean givenBack = body.path("givenBack").asBoolean(false);
        String intent = body.path("paymentIntentId").asString("");
        Deposit deposit = intent.isEmpty() ? null : deposits.findByPaymentIntentId(intent).orElse(null);

        if (deposit == null || !DepositService.CURRENCY.equals(currency)) {
            accounts.quarantineReceipt("STRIPE", reference + (givenBack ? ":back" : ""), deposit == null ? null : deposit.getId(),
                    deposit == null ? "REVERSAL_OF_UNKNOWN_DEPOSIT" : "REVERSAL_IN_OTHER_CURRENCY", currency, amount.toPlainString(), message);
            log.warn("Card reversal {} is kept for a person: no NGN deposit belongs to it", reference);
            return;
        }
        if (deposit.getStatus() == DepositStatus.PENDING) {
            throw new IllegalStateException("deposit " + deposit.getId() + " is not settled yet; the reversal waits for it");
        }
        BigDecimal fromCustomer = deposit.getStatus() == DepositStatus.COMPLETED ? amount.min(deposit.getAmount()) : BigDecimal.ZERO;
        BigDecimal fromSuspense = amount.subtract(fromCustomer);
        if (fromSuspense.signum() > 0) {
            accounts.postEntry("DEPOSIT_SUSPENSE", "card-reversal-" + reference + (givenBack ? "-suspense-back" : "-suspense"),
                    deposit.getId(), eventId, List.of(
                            line(DepositSettlementService.SUSPENSE, givenBack ? "CREDIT" : "DEBIT", fromSuspense),
                            line(DepositSettlementService.CLEARING, givenBack ? "DEBIT" : "CREDIT", fromSuspense)));
        }
        if (fromCustomer.signum() > 0) {
            accounts.reverseCardMoney(reference, deposit.getId(), deposit.getAccountNumber(), fromCustomer.toPlainString(), givenBack);
        }
        jdbc.update("INSERT INTO wallet_audit_log (actor, action, entity_type, entity_id, details)"
                        + " VALUES ('wallet-service', ?, 'deposit', ?, JSON_OBJECT('reference', ?, 'amount', ?))",
                givenBack ? "DEPOSIT_REVERSAL_RETURNED" : "DEPOSIT_REVERSED", deposit.getId(), reference, amount.toPlainString());
    }

    private static LedgerLine line(String systemAccount, String side, BigDecimal amount) {
        return new LedgerLine(null, systemAccount, side, amount.toPlainString(), DepositService.CURRENCY);
    }
}
