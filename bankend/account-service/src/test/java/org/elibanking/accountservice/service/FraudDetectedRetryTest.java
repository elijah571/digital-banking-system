package org.elibanking.accountservice.service;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.elibanking.accountservice.config.KafkaRetryConfig;
import org.elibanking.accountservice.exception.AccountNotFoundException;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * A flagged account is always blocked, or its event is kept for a person. Real Kafka. This test has its own small context and its own
 * broker, because the listeners of the other test contexts share one consumer group and would take its events.
 */
@SpringBootTest(classes = FraudDetectedRetryTest.OnlyTheListener.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"kafka.retry.initial-interval-ms=50", "kafka.retry.max-interval-ms=100", "kafka.retry.max-elapsed-ms=1000"})
class FraudDetectedRetryTest {

    private static final String TOPIC = "fraud.detected";

    @Configuration
    @ImportAutoConfiguration({ServiceConnectionAutoConfiguration.class, KafkaAutoConfiguration.class})
    @Import({AccountEventConsumer.class, KafkaRetryConfig.class})
    static class OnlyTheListener {
        @Bean
        @ServiceConnection
        KafkaContainer broker() {
            return TestImages.kafka();
        }
    }

    @Autowired
    KafkaContainer broker;
    @MockitoBean
    AccountService accounts;

    @Test
    void aBlockThatFailsTwiceIsRetriedUntilItWorks() {
        String account = account();
        doThrow(new IllegalStateException("database down")).doThrow(new IllegalStateException("database down")).doNothing()
                .when(accounts).blockAccount(account);

        send(account, event(account));

        verify(accounts, timeout(30_000).times(3)).blockAccount(account);
        assertThat(deadLetters(account, Integer.MAX_VALUE, Duration.ofSeconds(3))).isEmpty();
    }

    @Test
    void aBlockThatAlwaysFailsIsKeptAndTheNextOneWorks() {
        String account = account();
        doThrow(new IllegalStateException("always fails")).when(accounts).blockAccount(account);

        send(account, event(account));

        assertThat(deadLetters(account, 1, Duration.ofSeconds(60))).singleElement().asString().contains(account);
        assertTheNextOneWorks();
    }

    @Test
    void anUnknownAccountIsNotRetried() {
        String account = account();
        doThrow(new AccountNotFoundException("no such account")).when(accounts).blockAccount(account);

        send(account, event(account));

        assertThat(deadLetters(account, 1, Duration.ofSeconds(60))).hasSize(1);
        verify(accounts, times(1)).blockAccount(account);
    }

    @Test
    void badJsonIsKeptUnchangedAndTheNextOneWorks() {
        String key = UUID.randomUUID().toString();

        send(key, "{ this is not json");

        assertThat(deadLetters(key, 1, Duration.ofSeconds(60))).containsExactly("{ this is not json");
        assertTheNextOneWorks();
    }

    private void assertTheNextOneWorks() {
        String account = account();
        doNothing().when(accounts).blockAccount(account);
        send(account, event(account));
        verify(accounts, timeout(30_000)).blockAccount(account);
    }

    private static String account() {
        return "acc-" + UUID.randomUUID();
    }

    private static String event(String account) {
        return "{\"eventId\":\"" + UUID.randomUUID() + "\",\"type\":\"" + TOPIC + "\",\"version\":1,\"payload\":{\"accountNumber\":\""
                + account + "\"}}";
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
