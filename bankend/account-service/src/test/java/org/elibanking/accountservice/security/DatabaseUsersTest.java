package org.elibanking.accountservice.security;

import org.elibanking.common.testsupport.TestImages;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** scripts/db-users.sh: each service has its own database user, which can run its migrations and reach no other database (DB-1). */
class DatabaseUsersTest {

    private record Service(String folder, String name, String user, String database) {
        String password() {
            return "test-only-password-" + user.replace('_', '-');
        }
    }

    private static final List<Service> SERVICES = List.of(
            new Service("auth-service", "AUTH", "auth_svc", "auth_db"),
            new Service("account-service", "ACCOUNT", "account_svc", "account_db"),
            new Service("wallet-service", "WALLET", "wallet_svc", "wallet_db"),
            new Service("transaction-service", "TRANSACTION", "transaction_svc", "transaction_db"),
            new Service("payment-service", "PAYMENT", "payment_svc", "payment_db"),
            new Service("fraud-detection-service", "FRAUD", "fraud_svc", "fraud_detection_db"),
            new Service("notification-service", "NOTIFICATION", "notification_svc", "notification_db"));

    private static final MySQLContainer MYSQL = TestImages.mysql()
            .withCopyFileToContainer(MountableFile.forHostPath("../scripts/db-users.sh"), "/db-users.sh");

    @BeforeAll
    static void makeTheUsers() throws Exception {
        MYSQL.start();
        ExecResult result = run(null, null);
        assertEquals(0, result.getExitCode(), result.getStderr());
        for (Service service : SERVICES) {
            assertFalse((result.getStdout() + result.getStderr()).contains(service.password()), "no password is printed");
        }
    }

    @AfterAll
    static void stop() {
        MYSQL.stop();
    }

    @Test
    void everyServiceRunsItsMigrationsAndCannotReachAnotherDatabase() throws Exception {
        for (Service service : SERVICES) {
            Path migrations = Path.of("..", service.folder(), "src/main/resources/db/migration");
            if (Files.isDirectory(migrations)) {
                int applied = Flyway.configure().dataSource(url(service.database()), service.user(), service.password())
                        .locations("filesystem:" + migrations).load().migrate().migrationsExecuted;
                try (Stream<Path> files = Files.list(migrations)) {
                    assertEquals(files.count(), applied, service.folder());
                }
            }
        }
        for (Service service : SERVICES) {
            for (Service other : SERVICES) {
                if (service != other) {
                    assertThrows(SQLException.class, () -> login(service, other.database()), service.user() + " in " + other.database());
                }
            }
            try (Connection db = login(service, service.database()); var statement = db.createStatement()) {
                if (!service.name().equals("AUTH")) {
                    assertDenied(() -> statement.executeQuery("SELECT * FROM auth_db.users"));
                }
                if (!service.name().equals("ACCOUNT")) {
                    assertDenied(() -> statement.executeUpdate("UPDATE account_db.ledger_account SET balance = 1000000"));
                }
                assertDenied(() -> statement.executeUpdate("CREATE DATABASE thief"));
                assertDenied(() -> statement.executeUpdate("CREATE USER thief"));
                assertDenied(() -> statement.executeQuery("SELECT * FROM mysql.user"));
                assertDenied(() -> statement.executeUpdate("GRANT SELECT ON " + service.database() + ".* TO 'auth_svc'@'%'"));
                List<String> databases = new ArrayList<>();
                try (ResultSet rows = statement.executeQuery("SHOW DATABASES")) {
                    while (rows.next()) {
                        databases.add(rows.getString(1));
                    }
                }
                databases.removeAll(List.of("information_schema", "performance_schema"));
                assertEquals(List.of(service.database()), databases);
            }
        }
    }

    /** An older install can have a user with too many rights. The next run takes them away, and also sets a new password. */
    @Test
    void anotherRunKeepsTheDataAndRemovesExtraRights() throws Exception {
        Service fraud = SERVICES.get(5);
        Service notification = SERVICES.get(6);
        try (Connection db = login(fraud, fraud.database()); var statement = db.createStatement()) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS kept (id INT)");
            statement.executeUpdate("INSERT INTO kept VALUES (7)");
        }
        try (Connection root = DriverManager.getConnection(url("mysql"), "root", MYSQL.getPassword()); var statement = root.createStatement()) {
            statement.executeUpdate("GRANT ALL ON *.* TO 'fraud_svc'@'%' WITH GRANT OPTION");
            statement.executeUpdate("ALTER USER 'notification_svc'@'%' IDENTIFIED BY 'an-old-password-0123'");
        }
        login(fraud, "auth_db").close();
        assertThrows(SQLException.class, () -> login(notification, notification.database()));

        ExecResult result = run(null, null);

        assertEquals(0, result.getExitCode(), result.getStderr());
        assertThrows(SQLException.class, () -> login(fraud, "auth_db"));
        login(notification, notification.database()).close();
        try (Connection db = login(fraud, fraud.database()); ResultSet rows = db.createStatement().executeQuery("SELECT id FROM kept")) {
            assertTrue(rows.next());
            assertEquals(7, rows.getInt(1));
        }
    }

    @Test
    void aMissingShortSharedOrUnsafePasswordStopsTheScript() throws Exception {
        for (String bad : List.of("", "short", SERVICES.get(0).password(), "x' OR '1'='1' -- 0123456789")) {
            ExecResult result = run("WALLET_DB_PASSWORD", bad);
            assertEquals(1, result.getExitCode());
            assertTrue(result.getStderr().contains("_DB_PASSWORD"), result.getStderr());
        }
        ExecResult wrongAdmin = run("MYSQL_ADMIN_PASSWORD", "wrong");
        assertEquals(1, wrongAdmin.getExitCode());
        assertTrue(wrongAdmin.getStderr().contains("refuses the admin password"), wrongAdmin.getStderr());
    }

    private static ExecResult run(String changed, String value) throws Exception {
        List<String> command = new ArrayList<>(List.of("env", "MYSQL_HOST=127.0.0.1", "MYSQL_ADMIN_PASSWORD=" + MYSQL.getPassword()));
        SERVICES.forEach(service -> command.add(service.name() + "_DB_PASSWORD=" + service.password()));
        if (changed != null) {
            command.add(changed + "=" + value);
        }
        command.addAll(List.of("bash", "/db-users.sh"));
        return MYSQL.execInContainer(command.toArray(String[]::new));
    }

    private static Connection login(Service service, String database) throws SQLException {
        return DriverManager.getConnection(url(database), service.user(), service.password());
    }

    private static String url(String database) {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306) + "/" + database
                + "?sslMode=DISABLED&allowPublicKeyRetrieval=true";
    }

    private interface Sql {
        Object run() throws SQLException;
    }

    /** Denied, and not failed for another reason: MySQL answers "denied" with SQL state 42000 and one of these codes. */
    private static void assertDenied(Sql sql) {
        SQLException error = assertThrows(SQLException.class, sql::run);
        assertTrue(List.of(1044, 1142, 1227, 1410).contains(error.getErrorCode()), error.getErrorCode() + " " + error.getMessage());
    }
}
