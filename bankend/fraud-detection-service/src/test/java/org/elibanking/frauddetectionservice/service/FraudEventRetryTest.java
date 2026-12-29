package org.elibanking.frauddetectionservice.service;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.elibanking.frauddetectionservice.TestcontainersConfiguration;
import org.elibanking.frauddetectionservice.client.AccountServiceClient;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A fraud check is never lost, and repeating it never changes the answer. Real Kafka and Redis; account-service is mocked. */
@SpringBootTest(properties = {
        "internal-auth.private-key=" + TestServiceKeys.FRAUD,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS,
        "kafka.retry.initial-interval-ms=50", "kafka.retry.max-interval-ms=100", "kafka.retry.max-elapsed-ms=1000"})
@Import(TestcontainersConfiguration.class)
class FraudEventRetryTest {

    private static final String INITIATED = "transaction.initiated";
    private static final String DEAD_LETTERS = "transaction.initiated.DLT";
    private static final String CLEAN = "fraud.check.clean";
    private static final String SUSPICIOUS = "transaction.verification.required";

    @Autowired
    FraudDetectionService service;
    @Autowired
    RedisTemplate<String, String> redis;
    @Autowired
    KafkaConnectionDetails kafka;
    @MockitoBean
    AccountServiceClient accounts;

    // ---------------------------------------------------------------- the same answer every time

    @Test
    void theSameTransactionTwiceGivesTheSameVerdictAndCountsOnce() {
        String account = account();
        String id = UUID.randomUUID().toString();
        when(accounts.getBalance(account)).thenReturn(new BigDecimal("1000000"));
        redis.opsForValue().set("fraud:average_amount:" + account, "100");

        // 600 is over 5 x 100. The average then moves to 350, so a fresh check of the same amount would be clean.
        service.checkTransaction(payload(id, account, "600"));
        service.checkTransaction(payload(id, account, "600"));

        assertThat(values(SUSPICIOUS, id, 2)).hasSize(2).allMatch(value -> value.contains("Unusual Transaction amount"));
        assertThat(redis.opsForValue().get("fraud-velocity:" + account)).isEqualTo("1");
        assertThat(redis.opsForValue().get("fraud:average_amount:" + account)).isEqualTo("350.00");
        verify(accounts, times(1)).getBalance(account);
        assertThat(redis.getExpire("fraud:verdict:" + id)).isGreaterThan(Duration.ofDays(6).toSeconds());
    }

    @Test
    void aRepeatAfterACrashBeforeTheVerdictDoesNotCountAgain() {
        String account = account();
        String id = UUID.randomUUID().toString();
        when(accounts.getBalance(account)).thenReturn(new BigDecimal("1000000"));
        service.checkTransaction(payload(id, account, "100"));
        redis.delete("fraud:verdict:" + id); // counted, and then stopped before the verdict was saved

        service.checkTransaction(payload(id, account, "100"));

        assertThat(redis.opsForValue().get("fraud-velocity:" + account)).isEqualTo("1");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aFailedSendIsRepeatedWithTheSameVerdict() {
        KafkaTemplate<String, Object> broker = mock(KafkaTemplate.class);
        when(broker.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")))
                .thenReturn(CompletableFuture.completedFuture(null));
        FraudDetectionService checker = new FraudDetectionService(accounts, broker, redis);
        ReflectionTestUtils.setField(checker, "maxTransactionPerMinute", 5);
        ReflectionTestUtils.setField(checker, "suspiciousAmountMultiplier", new BigDecimal("5"));
        ReflectionTestUtils.setField(checker, "maxBalancePercentage", new BigDecimal("0.90"));
        String account = account();
        String id = UUID.randomUUID().toString();
        when(accounts.getBalance(account)).thenReturn(new BigDecimal("50"));   // 1000 before the hold of 950

        assertThatThrownBy(() -> checker.checkTransaction(payload(id, account, "950"))).hasRootCauseMessage("broker down");
        checker.checkTransaction(payload(id, account, "950"));

        ArgumentCaptor<ProducerRecord<String, Object>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(broker, times(2)).send(sent.capture());
        assertThat(sent.getAllValues()).allMatch(record -> record.topic().equals(SUSPICIOUS));
        assertThat(redis.opsForValue().get("fraud-velocity:" + account)).isEqualTo("1");
    }

    // ---------------------------------------------------------------- retry, then the dead-letter topic

    @Test
    void aCheckThatFailsTwiceIsRetriedUntilItWorks() {
        String account = account();
        String id = UUID.randomUUID().toString();
        when(accounts.getBalance(account))
                .thenThrow(new IllegalStateException("account-service down"))
                .thenThrow(new IllegalStateException("account-service down"))
                .thenReturn(new BigDecimal("1000000"));

        send(id, event(id, account, "\"100\""));

        assertThat(values(CLEAN, id, 1)).hasSize(1);
        verify(accounts, times(3)).getBalance(account);
        assertThat(valuesNow(DEAD_LETTERS, id)).isEmpty();
    }

    @Test
    void aCheckThatAlwaysFailsGoesToTheDeadLetterTopicAndTheNextOneWorks() {
        String broken = account();
        String brokenId = UUID.randomUUID().toString();
        when(accounts.getBalance(broken)).thenThrow(new IllegalStateException("always fails"));

        send(brokenId, event(brokenId, broken, "\"100\""));

        assertThat(values(DEAD_LETTERS, brokenId, 1)).singleElement().asString().contains(brokenId, broken);
        assertTheNextEventIsChecked();
    }

    @Test
    void badJsonGoesToTheDeadLetterTopicUnchangedAndTheNextEventWorks() {
        String key = UUID.randomUUID().toString();

        send(key, "{ this is not json");

        assertThat(values(DEAD_LETTERS, key, 1)).containsExactly("{ this is not json");
        assertTheNextEventIsChecked();
    }

    @Test
    void anEventWithNoUsableAmountIsNotRetried() {
        String account = account();
        String id = UUID.randomUUID().toString();

        send(id, event(id, account, "\"lots\""));

        assertThat(values(DEAD_LETTERS, id, 1)).hasSize(1);
        verify(accounts, never()).getBalance(account);
    }

    // ---------------------------------------------------------------- helpers

    private void assertTheNextEventIsChecked() {
        String account = account();
        String id = UUID.randomUUID().toString();
        when(accounts.getBalance(account)).thenReturn(new BigDecimal("1000000"));
        send(id, event(id, account, "\"100\""));
        assertThat(values(CLEAN, id, 1)).hasSize(1);
    }

    private static String account() {
        return String.valueOf(ThreadLocalRandom.current().nextLong(1_000_000_000L, 10_000_000_000L));
    }

    private static Map<String, Object> payload(String id, String account, String amount) {
        return Map.of("transactionId", id, "senderAccountNumber", account, "amount", amount);
    }

    private static String event(String id, String account, String amount) {
        return "{\"eventId\":\"" + UUID.randomUUID() + "\",\"type\":\"" + INITIATED + "\",\"version\":1,\"payload\":{\"transactionId\":\""
                + id + "\",\"senderAccountNumber\":\"" + account + "\",\"amount\":" + amount + "}}";
    }

    private void send(String key, String value) {
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafka.getBootstrapServers()),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            producer.send(new ProducerRecord<>(INITIATED, key, value));
        }
    }

    /** Waits until the topic holds {@code expected} records with this key. */
    private List<String> values(String topic, String key, int expected) {
        return read(topic, key, expected, Duration.ofSeconds(60));
    }

    /** What the topic holds now. */
    private List<String> valuesNow(String topic, String key) {
        return read(topic, key, Integer.MAX_VALUE, Duration.ofSeconds(3));
    }

    private List<String> read(String topic, String key, int expected, Duration limit) {
        List<String> found = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafka.getBootstrapServers()),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.METADATA_MAX_AGE_CONFIG, 1000,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of(topic));
            long deadline = System.nanoTime() + limit.toNanos();
            while (found.size() < expected && System.nanoTime() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(200))) {
                    if (key.equals(record.key())) {
                        found.add(record.value());
                    }
                }
            }
        }
        return found;
    }
}
