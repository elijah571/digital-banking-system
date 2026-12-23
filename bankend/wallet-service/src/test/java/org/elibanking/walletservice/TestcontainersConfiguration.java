package org.elibanking.walletservice;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.elibanking.common.testsupport.TestImages;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;

/**
 * Real MySQL in Docker for integration tests (the same version as compose.yaml). One MySQL serves the whole test JVM, and
 * Testcontainers removes it when the JVM exits. Tests never use the dev stack: {@link DevStackGuard} stops the context if the
 * datasource is on a dev-stack port.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    private static final MySQLContainer MYSQL = TestImages.mysql().withStartupTimeout(Duration.ofMinutes(3));
    private static final GenericContainer<?> REDIS = TestImages.redis();

    @Bean
    @ServiceConnection
    MySQLContainer mysqlContainer() {
        startOnce(MYSQL);
        return MYSQL;
    }

    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redisContainer() {
        startOnce(REDIS);
        return REDIS;
    }

    private static synchronized void startOnce(GenericContainer<?> container) {
        if (!container.isRunning()) {
            container.start();
        }
    }

    /** Test values for the token secrets and the PIN secrets. Each is at least 32 bytes, as the application requires. */
    @Bean
    DynamicPropertyRegistrar testSecrets() {
        return registry -> {
            registry.add("auth.public-key", () -> TestServiceKeys.LOGIN_PUBLIC);
            registry.add("internal-auth.private-key", () -> TestServiceKeys.WALLET);
            registry.add("internal-auth.public-keys", () -> TestServiceKeys.PUBLIC_KEYS);
            registry.add("pin.pepper", () -> "wallet-test-pepper-0123456789abcdefghij");
            registry.add("pin.otp-hmac-key", () -> "wallet-test-otp-hmac-key-0123456789abcdef");
            // The Kafka address defaults to localhost:9092, which is the dev broker (compose publishes it). No context may reach it:
            // the listeners and the wallet_outbox relay stay off, and the admin creates no topics. A test that needs Kafka starts its own
            // listeners on its own broker (DepositEventKafkaTest).
            registry.add("spring.kafka.listener.auto-startup", () -> "false");
            registry.add("spring.kafka.admin.auto-create", () -> "false");
            registry.add("outbox.relay.enabled", () -> "false");
            registry.add("wallet.deposits.expiry-job.enabled", () -> "false");
            registry.add("wallet.own-bank.code", () -> "999");
            registry.add("wallet.own-bank.name", () -> "Test Own Bank");
            // Test limits only. The real values are the business's, and they are required in .env (compose).
            registry.add("wallet.withdrawals.min", () -> "100.00");
            registry.add("wallet.withdrawals.max", () -> "1000000.00");
            registry.add("wallet.withdrawals.daily-max", () -> "5000000.00");
            registry.add("wallet.withdrawals.approval-threshold", () -> "100000.00");
            registry.add("wallet.withdrawals.expiry-job.enabled", () -> "false");
            registry.add("wallet.payouts.process-job.enabled", () -> "false");
        };
    }

    /** Runs first. If the datasource this context uses is on a dev-stack port, the context does not start. */
    @Bean
    DevStackGuardCheck devStackGuard(DataSource dataSource) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            List<String> problems = DevStackGuard.problems("the datasource",
                    DevStackGuard.hostPortOfJdbcUrl(connection.getMetaData().getURL()));
            if (!problems.isEmpty()) {
                throw new IllegalStateException(String.join("; ", problems));
            }
        }
        return new DevStackGuardCheck();
    }

    /** A marker bean, so the guard runs as part of the context. */
    public static final class DevStackGuardCheck {
    }
}
