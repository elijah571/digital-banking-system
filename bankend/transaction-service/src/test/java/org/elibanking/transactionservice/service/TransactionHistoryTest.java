package org.elibanking.transactionservice.service;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.elibanking.transactionservice.TestcontainersConfiguration;
import org.elibanking.transactionservice.dto.TransactionResponse;
import org.elibanking.transactionservice.security.Caller;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The history of an account has the money it sent and the money it received. The settings are those of TransactionQueryCountTest, to share its database. */
@SpringBootTest(properties = {"transfer.pin-required=false", "outbox.relay.enabled=false", "transfer.recovery.enabled=false",
        "internal-auth.private-key=" + TestServiceKeys.TRANSACTION,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS,
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC,
        "otp.hmac-key=transaction-query-test-otp-hmac-secret-0123456789"})
@Import(TestcontainersConfiguration.class)
@Transactional
class TransactionHistoryTest {

    private static final Caller STAFF = new Caller("history-admin", "history@example.test", "ADMIN");

    @Autowired TransactionalService transactions;
    @Autowired JdbcTemplate jdbc;

    private final String ada = "ada-" + UUID.randomUUID();
    private final String bola = "bola-" + UUID.randomUUID();
    private LocalDateTime time = LocalDateTime.now().minusHours(1);

    @Test
    void theReceiverSeesMoneyThatArrivedAndNothingElse() {
        String arrived = insert(ada, bola, "COMPLETED");
        insert(ada, bola, "FLAGGED");
        insert(ada, bola, "PENDING_VERIFICATION");
        insert(ada, bola, "SETTLING");
        String sent = insert(bola, ada, "FLAGGED");

        assertEquals(List.of(sent, arrived), ids(bola));
    }

    @Test
    void theSenderStillSeesEveryTransferTheyMade() {
        String one = insert(ada, bola, "COMPLETED");
        String two = insert(ada, bola, "FLAGGED");
        String three = insert(ada, bola, "PROCESSING");

        assertEquals(List.of(three, two, one), ids(ada));
    }

    private List<String> ids(String account) {
        return transactions.getTransactionHistory(account, STAFF).stream().map(TransactionResponse::getId).toList();
    }

    private String insert(String sender, String receiver, String status) {
        String id = UUID.randomUUID().toString();
        time = time.plusMinutes(1);
        jdbc.update("""
                INSERT INTO transactions (id, sender_account_number, sender_user_id, receiver_account_number,
                                          reference_number, type, status, amount, created_at, version)
                VALUES (?, ?, 'user', ?, ?, 'TRANSFER', ?, ?, ?, 0)
                """, id, sender, receiver, "history-" + id, status, new BigDecimal("1.00"), time);
        return id;
    }
}
