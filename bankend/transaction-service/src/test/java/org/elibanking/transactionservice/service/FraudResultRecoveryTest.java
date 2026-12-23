package org.elibanking.transactionservice.service;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.elibanking.transactionservice.TestcontainersConfiguration;
import org.elibanking.transactionservice.client.AccountService;
import org.elibanking.transactionservice.client.LedgerClient;
import org.elibanking.transactionservice.entity.Transaction;
import org.elibanking.transactionservice.entity.TransactionStatus;
import org.elibanking.transactionservice.entity.TransactionType;
import org.elibanking.transactionservice.repository.TransactionRepository;
import org.elibanking.transactionservice.security.UserTokens;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The money of a transfer never stays on hold because a fraud result got lost. Real MySQL, Kafka and Redis; the ledger is mocked. The
 * scheduled jobs are off, and the test runs them itself.
 */
@SpringBootTest(properties = {"transfer.pin-required=false", "internal-auth.private-key=" + TestServiceKeys.TRANSACTION,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS,
        "otp.hmac-key=transaction-service-test-otp-hmac-key-0123456789",
        "auth.jwt-secret=" + UserTokens.SECRET, "outbox.relay.enabled=false", "transfer.recovery.enabled=false",
        "kafka.retry.initial-interval-ms=100", "kafka.retry.max-interval-ms=200", "kafka.retry.max-elapsed-ms=2000"})
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class FraudResultRecoveryTest {

    private static final String CLEAN = "fraud.check.clean";
    private static final String VERIFY = "transaction.verification.required";

    @Autowired
    FraudCheckRecovery recovery;
    @Autowired
    TransactionalService transfers;
    @Autowired
    TransactionEventConsumer consumer;
    @Autowired
    TransactionRepository transactions;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    KafkaConnectionDetails kafka;
    @MockitoBean
    AccountService accountService;
    @MockitoBean
    LedgerClient ledger;

    @BeforeEach
    void theLedgerAccepts() {
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));
    }

    // ---------------------------------------------------------------- a held transfer with no fraud result

    @Test
    void aStuckTransferIsCheckedAgainAndCompletesOnce() {
        String id = heldTransfer(6);

        recovery.recover();

        assertEquals(2, requests(id), "the first request, and one more");
        // Both results arrive in the end. The receiver is paid once.
        send(CLEAN, id, result(id));
        send(CLEAN, id, result(id));
        waitFor(() -> status(id) == TransactionStatus.COMPLETED);
        send(CLEAN, id, result(id));
        consumer.consumeFraudCheckCleanResult(Map.of("transactionId", id));
        verify(ledger, times(1)).post(argThat(entry -> entry.idempotencyKey().equals("tx-" + id + "-final")));
        recovery.recover();
        assertEquals(2, requests(id), "a completed transfer is not checked again");
    }

    @Test
    void aTransferThatIsStillYoungIsLeftAlone() {
        String id = heldTransfer(4);
        recovery.recover();
        assertEquals(1, requests(id));
    }

    @Test
    void nothingIsAddedWhileTheLastRequestHasNotReachedKafka() {
        String id = heldTransfer(60);
        jdbc.update("UPDATE transaction_outbox SET sent_at = NULL WHERE aggregate_id = ?", id);
        recovery.recover();
        assertEquals(1, requests(id), "Kafka was down: the request is still in the outbox");
        assertEquals(0, retries(id), "and no try is used up");
        jdbc.update("UPDATE transaction_outbox SET sent_at = NOW(6) WHERE aggregate_id = ?", id);
    }

    @Test
    void aTransferThatWaitsForItsCodeIsLeftAlone() {
        String id = heldTransfer(60);
        assertTrue(transfers.claimPendingVerification(id));
        recovery.recover();
        assertEquals(1, requests(id));
    }

    @Test
    void theWaitGrowsAndAfterFiveTriesStaffAreToldOnceAndNothingIsRefunded(CapturedOutput output) {
        String id = heldTransfer(6);
        long[] minutes = {5, 10, 20, 40, 80};
        for (int retry = 1; retry <= 5; retry++) {
            LocalDateTime before = LocalDateTime.now();
            recovery.recover();
            recovery.recover(); // too early for the next one
            assertEquals(retry, retries(id));
            assertEquals(retry + 1, requests(id));
            Duration wait = Duration.between(before, jdbc.queryForObject(
                    "SELECT fraud_check_retry_at FROM transactions WHERE id = ?", LocalDateTime.class, id));
            assertTrue(wait.minusMinutes(minutes[retry - 1]).abs().compareTo(Duration.ofSeconds(30)) < 0, "wait " + wait);
            markSentAndDue(id);
        }

        recovery.recover();
        recovery.recover();
        recovery.recover();

        assertEquals(6, requests(id), "the first request and five more, then it stops");
        assertEquals(1, output.getOut().split("STUCK_TRANSFER transaction " + id, -1).length - 1, "one alert");
        assertEquals(TransactionStatus.PROCESSING, status(id));
        verify(ledger, never()).post(argThat(entry -> entry.idempotencyKey().contains(id)));
    }

    @Test
    void twoJobsAtOnceAskOnlyOnce() throws Exception {
        for (int round = 0; round < 20; round++) {
            String id = heldTransfer(6);
            Concurrently.together(() -> {
                recovery.recover();
                return null;
            }, () -> {
                recovery.recover();
                return null;
            });
            assertEquals(2, requests(id), "round " + round);
            assertEquals(1, retries(id));
        }
    }

    // ---------------------------------------------------------------- a result that fails

    @Test
    void aCleanResultThatFailsAtFirstIsRetried() throws Exception {
        String id = heldTransfer(0);
        jdbc.update("UPDATE transactions SET held_at = NULL WHERE id = ?", id); // the result came before the hold: it is refused

        send(CLEAN, id, result(id));
        Thread.sleep(500);
        assertEquals(TransactionStatus.PROCESSING, status(id));
        jdbc.update("UPDATE transactions SET held_at = ? WHERE id = ?", LocalDateTime.now(), id);

        waitFor(() -> status(id) == TransactionStatus.COMPLETED);
    }

    @Test
    void resultsThatNeverWorkAreKeptAndTheNextOneWorks() {
        String unheldClean = heldTransfer(0);
        String unheldVerify = heldTransfer(0);
        jdbc.update("UPDATE transactions SET held_at = NULL WHERE id IN (?, ?)", unheldClean, unheldVerify);
        String badJson = UUID.randomUUID().toString();

        send(CLEAN, unheldClean, result(unheldClean));
        send(VERIFY, unheldVerify, result(unheldVerify));
        send(CLEAN, badJson, "{ this is not json");

        assertEquals(1, deadLetters(CLEAN, unheldClean).size());
        assertEquals(1, deadLetters(VERIFY, unheldVerify).size());
        assertEquals(List.of("{ this is not json"), deadLetters(CLEAN, badJson));
        String next = heldTransfer(0);
        send(CLEAN, next, result(next));
        waitFor(() -> status(next) == TransactionStatus.COMPLETED);
        jdbc.update("UPDATE transactions SET status = 'FAILED' WHERE id IN (?, ?)", unheldClean, unheldVerify);
    }

    @Test
    void whenTheCodeCannotBeStoredTheTransferGoesBackAndTheRetrySendsIt() {
        String id = heldTransfer(0);

        assertThrows(IllegalStateException.class, () -> transfers.startVerification(id, () -> {
            throw new IllegalStateException("Redis is down");
        }));
        assertEquals(TransactionStatus.PROCESSING, status(id), "not left waiting for a code that was never sent");

        send(VERIFY, id, result(id));

        waitFor(() -> status(id) == TransactionStatus.PENDING_VERIFICATION);
        assertEquals(1, events("notification.otp", id));
    }

    // ---------------------------------------------------------------- helpers

    /** A transfer that was held {@code minutesAgo}, and whose request for a fraud check already went to Kafka. */
    private String heldTransfer(int minutesAgo) {
        Transaction transaction = new Transaction();
        transaction.setSenderAccountNumber(account());
        transaction.setSenderUserId("owner-" + UUID.randomUUID());
        transaction.setReceiverAccountNumber(account());
        transaction.setReferenceNumber("REF-STUCK-" + UUID.randomUUID());
        transaction.setType(TransactionType.TRANSFER);
        transaction.setStatus(TransactionStatus.PROCESSING);
        transaction.setAmount(new BigDecimal("250.00"));
        transaction.setHeldAt(LocalDateTime.now().minusMinutes(minutesAgo));
        String id = transactions.saveAndFlush(transaction).getId();
        tx.executeWithoutResult(status -> transfers.appendInitiated(transaction));
        jdbc.update("UPDATE transaction_outbox SET sent_at = NOW(6) WHERE aggregate_id = ?", id);
        return id;
    }

    private void markSentAndDue(String id) {
        jdbc.update("UPDATE transaction_outbox SET sent_at = NOW(6) WHERE aggregate_id = ?", id);
        jdbc.update("UPDATE transactions SET fraud_check_retry_at = ? WHERE id = ?", LocalDateTime.now().minusSeconds(1), id);
    }

    private static String account() {
        return String.format("%010d", ThreadLocalRandom.current().nextLong(1_000_000_000L));
    }

    private int requests(String id) {
        return events("transaction.initiated", id);
    }

    private int events(String topic, String id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM transaction_outbox WHERE topic = ? AND aggregate_id = ?", Integer.class, topic, id);
    }

    private int retries(String id) {
        return jdbc.queryForObject("SELECT fraud_check_retries FROM transactions WHERE id = ?", Integer.class, id);
    }

    private TransactionStatus status(String id) {
        return transactions.findById(id).orElseThrow().getStatus();
    }

    private static String result(String id) {
        return "{\"eventId\":\"" + UUID.randomUUID() + "\",\"version\":1,\"payload\":{\"transactionId\":\"" + id
                + "\",\"accountNumber\":\"1000000001\",\"reason\":\"test\",\"amount\":250.00}}";
    }

    private static void waitFor(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "it did not happen within 30 seconds");
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private void send(String topic, String key, String value) {
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafka.getBootstrapServers()),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            producer.send(new ProducerRecord<>(topic, key, value));
        }
    }

    /** Waits for a dead letter with this key. */
    private List<String> deadLetters(String topic, String key) {
        List<String> found = new ArrayList<>();
        try (KafkaConsumer<String, String> reader = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafka.getBootstrapServers()),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            reader.subscribe(List.of(topic + ".DLT"));
            long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
            while (found.isEmpty() && System.nanoTime() < deadline) {
                for (ConsumerRecord<String, String> record : reader.poll(Duration.ofMillis(200))) {
                    if (key.equals(record.key())) {
                        found.add(record.value());
                    }
                }
            }
        }
        return found;
    }
}
