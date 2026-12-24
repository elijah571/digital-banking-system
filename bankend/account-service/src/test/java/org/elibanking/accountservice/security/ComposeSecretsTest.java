package org.elibanking.accountservice.security;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The compose files decide which container gets which key. A private key signs the calls of one service, so it must go to that service
 * and to no other. Otherwise one break-in would again open every service (SEC-1). The test reads both files, so a mistake fails the build.
 */
class ComposeSecretsTest {

    private static final String BASE = "../compose.yaml";
    private static final String PROD = "../compose.prod.yaml";
    private static final List<String> SERVICES = List.of("account-service", "transaction-service", "wallet-service", "payment-service",
            "fraud-detection-service", "notification-service", "auth-service", "api-gateway");
    private static final Map<String, String> PRIVATE_KEYS = Map.of(
            "transaction-service", "TRANSACTION_SERVICE_PRIVATE_KEY",
            "wallet-service", "WALLET_SERVICE_PRIVATE_KEY",
            "payment-service", "PAYMENT_SERVICE_PRIVATE_KEY",
            "fraud-detection-service", "FRAUD_SERVICE_PRIVATE_KEY",
            "notification-service", "NOTIFICATION_SERVICE_PRIVATE_KEY");

    @Test
    void everyPrivateKeyGoesOnlyToItsOwnService() throws IOException {
        for (String file : List.of(BASE, PROD)) {
            for (String service : SERVICES) {
                String environment = environment(file, service).toString();
                PRIVATE_KEYS.forEach((owner, key) -> {
                    if (!owner.equals(service)) {
                        assertFalse(environment.contains(key), file + ": " + service + " must not receive " + key);
                    } else if (file.equals(BASE)) {
                        assertTrue(environment.contains("INTERNAL_PRIVATE_KEY=${" + key), service + " needs " + key);
                    }
                });
            }
        }
    }

    /** With the private login key, a service could make itself an admin login (SEC-2). */
    @Test
    void onlyAuthServiceCanMakeALogin() throws IOException {
        for (String file : List.of(BASE, PROD)) {
            for (String service : SERVICES) {
                Map<String, Object> environment = environment(file, service);
                assertFalse(environment.containsKey("JWT_SECRET"), file + ": " + service + " must not receive a shared login secret");
                if (!service.equals("auth-service")) {
                    assertFalse(environment.toString().contains("LOGIN_PRIVATE_KEY"), file + ": " + service + " must not receive LOGIN_PRIVATE_KEY");
                }
            }
        }
        assertTrue(environment(BASE, "auth-service").containsKey("LOGIN_PRIVATE_KEY"));
        for (String service : List.of("auth-service", "account-service", "transaction-service", "wallet-service", "payment-service", "api-gateway")) {
            assertTrue(environment(BASE, service).containsKey("LOGIN_PUBLIC_KEY"), service + " checks logins");
        }
        for (String service : List.of("fraud-detection-service", "notification-service")) {
            assertFalse(environment(BASE, service).containsKey("LOGIN_PUBLIC_KEY"), service + " takes no logins");
        }
    }

    /** Each service has its own database user, and none has the root password (DB-1). */
    @Test
    void everyServiceGetsOnlyItsOwnDatabaseLogin() throws IOException {
        Map<String, String> users = Map.of("auth-service", "auth", "account-service", "account", "wallet-service", "wallet",
                "transaction-service", "transaction", "payment-service", "payment", "fraud-detection-service", "fraud",
                "notification-service", "notification");
        for (String service : SERVICES) {
            Map<String, Object> environment = environment(BASE, service);
            String owner = users.get(service);
            if (owner != null) {
                assertEquals(owner + "_svc", environment.get("MYSQL_USER"));
                assertTrue(environment.get("MYSQL_PASSWORD").toString().startsWith("${" + owner.toUpperCase() + "_DB_PASSWORD:?"), service);
            }
            for (String file : List.of(BASE, PROD)) {
                String all = environment(file, service).toString();
                assertFalse(all.contains("ROOT_PASSWORD") || all.contains("ADMIN_PASSWORD=${MYSQL"), file + ": " + service + " must not receive the admin login");
                for (String other : users.values()) {
                    if (!other.equals(owner)) {
                        assertFalse(all.contains("${" + other.toUpperCase() + "_DB_PASSWORD"), file + ": " + service + " must not receive the login of " + other);
                    }
                }
            }
            assertFalse(environment(PROD, service).containsKey("MYSQL_USER"), service + " keeps its own user in production");
            assertFalse(environment(PROD, service).containsKey("MYSQL_PASSWORD"), service + " keeps its own password in production");
        }
    }

    /** The same callers as in the allow-list of each service. */
    @Test
    void everyServiceKnowsOnlyTheCallersItAccepts() throws IOException {
        Map<String, List<String>> callers = Map.of(
                "account-service", List.of("transaction-service", "wallet-service", "payment-service", "fraud-detection-service"),
                "wallet-service", List.of("transaction-service", "wallet-service"),
                "transaction-service", List.of("wallet-service"),
                "payment-service", List.of("wallet-service"),
                "fraud-detection-service", List.of("wallet-service"),
                "auth-service", List.of("wallet-service", "notification-service"));
        for (var entry : callers.entrySet()) {
            String keys = (String) environment(BASE, entry.getKey()).get("INTERNAL_PUBLIC_KEYS");
            assertEquals(entry.getValue(), Arrays.stream(keys.split(",")).map(key -> key.substring(0, key.indexOf('='))).toList(),
                    entry.getKey());
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> environment(String file, String service) throws IOException {
        Map<String, Object> doc = load(file);
        Map<String, Object> services = (Map<String, Object>) doc.get("services");
        Map<String, Object> definition = (Map<String, Object>) services.get(service);
        Object environment = definition.get("environment");
        return environment == null ? Map.of() : (Map<String, Object>) environment;
    }

    /**
     * The compose files use two compose-only tags, {@code !reset} and {@code !override}, which SnakeYAML does not know.
     * They only change how a value merges, and the test reads environments as they are written, so the tags are dropped
     * before the file is parsed. Anchors and {@code <<:} merges are still resolved.
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> load(String file) throws IOException {
        String text = Files.readString(Path.of(file));
        String plain = text.replaceAll("(?m)(^|\\s)!(override|reset)(?=\\s|$)", "$1");
        return (Map<String, Object>) new Yaml(new SafeConstructor(new LoaderOptions())).load(plain);
    }
}
