package org.elibanking.accountservice.outbox;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxKafkaConfigTest {

    @Test
    void includesConfiguredTlsPropertiesInOutboxProducer() {
        KafkaProperties kafkaProperties = new KafkaProperties();
        kafkaProperties.getProperties().put("security.protocol", "SSL");
        kafkaProperties.getProperties().put("ssl.truststore.certificates", "ca-certificate");
        kafkaProperties.getProperties().put("ssl.keystore.certificate.chain", "client-certificate");
        kafkaProperties.getProperties().put("ssl.keystore.key", "client-private-key");
        KafkaConnectionDetails connection = () -> List.of("broker.example.com:9093");

        KafkaTemplate<String, String> template =
                new OutboxKafkaConfig().outboxKafkaTemplate(connection, kafkaProperties);
        Map<String, Object> properties = template.getProducerFactory().getConfigurationProperties();

        assertThat(properties)
                .containsEntry(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "broker.example.com:9093")
                .containsEntry("security.protocol", "SSL")
                .containsEntry("ssl.truststore.certificates", "ca-certificate")
                .containsEntry("ssl.keystore.certificate.chain", "client-certificate")
                .containsEntry("ssl.keystore.key", "client-private-key");
    }
}
