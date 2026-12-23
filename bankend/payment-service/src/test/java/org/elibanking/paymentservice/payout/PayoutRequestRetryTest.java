package org.elibanking.paymentservice.payout;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.elibanking.paymentservice.config.KafkaRetryConfig;
import org.elibanking.paymentservice.outbox.OutboxWriter;
import org.elibanking.common.testsupport.TestImages;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.testcontainers.service.connection.ServiceConnectionAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * A payout request from the wallet is saved, or kept for a person. A dropped one would leave a customer's money on hold (MONEY-1). Real
 * Kafka, with its own broker and a small context; the database is mocked.
 */
@SpringBootTest(classes = PayoutRequestRetryTest.OnlyTheListener.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"kafka.retry.initial-interval-ms=100", "kafka.retry.max-interval-ms=500", "kafka.retry.max-elapsed-ms=6000"})
class PayoutRequestRetryTest {

    private static final String TOPIC = "payout.requested";

    @Configuration
    @ImportAutoConfiguration({ServiceConnectionAutoConfiguration.class, KafkaAutoConfiguration.class})
    @Import({PayoutDispatchService.class, KafkaRetryConfig.class})
    static class OnlyTheListener {
        @Bean
        @ServiceConnection
        KafkaContainer broker() {
            return TestImages.kafka();
        }

        @Bean
        ObjectMapper mapper() {
            return new ObjectMapper();
        }
    }

    @Autowired
    KafkaContainer broker;
    @MockitoBean
    TransactionTemplate tx;
    @MockitoBean
    JdbcTemplate jdbc;
    @MockitoBean
    PayoutProvider provider;
    @MockitoBean
    OutboxWriter outbox;

    /** Spring Kafka's default gives up after ten quick tries, in less than a second. A database restart takes longer. */
    @Test
    void aRequestSurvivesADatabaseThatIsDownForLongerThanTenQuickTries() {
        long up = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        org.mockito.Mockito.doAnswer(call -> {
            if (System.nanoTime() < up) {
                throw new IllegalStateException("database down");
            }
            saved.add(1);
            return null;
        }).when(tx).executeWithoutResult(any());

        send("out-1", request("out-1"));

        long limit = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (saved.isEmpty() && System.nanoTime() < limit) {
            java.util.concurrent.locks.LockSupport.parkNanos(50_000_000);
        }
        assertThat(saved).hasSize(1);
        assertThat(deadLetters("out-1", Integer.MAX_VALUE, Duration.ofSeconds(2))).isEmpty();
    }

    private final List<Integer> saved = new java.util.concurrent.CopyOnWriteArrayList<>();

    @Test
    void aBadRequestIsKeptAndTheNextOneWorks() {
        send("bad-json", "{ this is not json");
        send("bad-key", request("not-a-payout"));
        doNothing().when(tx).executeWithoutResult(any());
        assertThat(deadLetters("bad-json", 1, Duration.ofSeconds(60))).containsExactly("{ this is not json");
        assertThat(deadLetters("bad-key", 1, Duration.ofSeconds(60))).hasSize(1);
        verify(tx, never()).executeWithoutResult(any());

        send("out-2", request("out-2"));
        verify(tx, timeout(30_000)).executeWithoutResult(any());
    }

    private static String request(String key) {
        return "{\"eventId\":\"" + UUID.randomUUID() + "\",\"type\":\"" + TOPIC + "\",\"payload\":{\"payoutKey\":\"" + key
                + "\",\"idempotencyKey\":\"" + key + "\",\"amount\":\"250.00\",\"currency\":\"NGN\",\"bankCode\":\"044\","
                + "\"destinationAccountNumber\":\"0123456789\",\"destinationAccountName\":\"A Customer\"}}";
    }

    private void send(String key, String value) {
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            producer.send(new ProducerRecord<>(TOPIC, key, value));
        }
    }

    /** Reads the dead letters with this key, until there are {@code expected} or the time is over. */
    private List<String> deadLetters(String key, int expected, Duration limit) {
        List<String> found = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of(TOPIC + ".DLT"));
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
