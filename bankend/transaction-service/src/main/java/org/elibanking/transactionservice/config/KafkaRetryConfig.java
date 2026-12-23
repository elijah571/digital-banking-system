package org.elibanking.transactionservice.config;

import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.elibanking.transactionservice.exception.TransactionNotFoundException;
import org.elibanking.transactionservice.service.InvalidTransactionEventException;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.util.backoff.ExponentialBackOff;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A fraud result that fails is retried for about two minutes, and then it moves to {@code <topic>.DLT}. It is never dropped: a dropped
 * result would leave the money of its transfer on hold. If the dead-letter topic cannot take it, the event is retried from the start.
 */
@Configuration
@Slf4j
public class KafkaRetryConfig {

    static final String DLT_SUFFIX = ".DLT";

    @Bean
    DefaultErrorHandler kafkaErrorHandler(DeadLetters deadLetters,
                                          @Value("${kafka.retry.initial-interval-ms:1000}") long initialInterval,
                                          @Value("${kafka.retry.max-interval-ms:30000}") long maxInterval,
                                          @Value("${kafka.retry.max-elapsed-ms:120000}") long maxElapsed) {
        ExponentialBackOff backOff = new ExponentialBackOff(initialInterval, 2.0);
        backOff.setMaxInterval(maxInterval);
        backOff.setMaxElapsedTime(maxElapsed);

        // Partition -1: Kafka picks one. The dead-letter topic can have fewer partitions than the original.
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(deadLetters.template(),
                (record, exception) -> new TopicPartition(record.topic() + DLT_SUFFIX, -1));
        DefaultErrorHandler handler = new DefaultErrorHandler((record, exception) -> {
            recoverer.accept(record, exception); // throws if it cannot publish, and then the record is not skipped
            log.error("DEAD_LETTER topic={} partition={} offset={} key={}", record.topic(), record.partition(), record.offset(),
                    record.key(), exception);
        }, backOff);
        // Bad JSON is not retried either: Spring Kafka already treats a DeserializationException as fatal.
        handler.addNotRetryableExceptions(InvalidTransactionEventException.class, TransactionNotFoundException.class);
        return handler;
    }

    @Bean
    NewTopic verificationRequiredDeadLetters() {
        return TopicBuilder.name("transaction.verification.required" + DLT_SUFFIX).partitions(1).replicas(1).build();
    }

    @Bean
    NewTopic fraudCheckCleanDeadLetters() {
        return TopicBuilder.name("fraud.check.clean" + DLT_SUFFIX).partitions(1).replicas(1).build();
    }

    @Bean
    DeadLetters deadLetters(KafkaConnectionDetails connection, KafkaProperties properties) {
        return new DeadLetters(connection, properties);
    }

    /**
     * The producer for dead letters. It is wrapped, because a second KafkaTemplate bean would switch off Spring Boot's own one. An
     * event that was read is written as JSON, and one that could not be read keeps its original bytes.
     */
    static final class DeadLetters implements DisposableBean {

        private final DefaultKafkaProducerFactory<Object, Object> producers;

        DeadLetters(KafkaConnectionDetails connection, KafkaProperties properties) {
            Map<String, Object> config = new HashMap<>(properties.buildProducerProperties());
            config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", connection.getBootstrapServers()));
            config.put(ProducerConfig.ACKS_CONFIG, "all");
            config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
            this.producers = new DefaultKafkaProducerFactory<>(config, DeadLetters::byType, DeadLetters::byType);
        }

        KafkaTemplate<Object, Object> template() {
            return new KafkaTemplate<>(producers);
        }

        private static Serializer<Object> byType() {
            Map<Class<?>, Serializer<?>> serializers = new LinkedHashMap<>();
            serializers.put(byte[].class, new ByteArraySerializer());
            serializers.put(String.class, new StringSerializer());
            serializers.put(Object.class, new JacksonJsonSerializer<>());
            return new DelegatingByTypeSerializer(serializers, true);
        }

        @Override
        public void destroy() {
            producers.destroy();
        }
    }
}
