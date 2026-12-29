package org.elibanking.common.security;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SecretRulesTest {

    private static final String GOOD = "p9Xk2vQ7mZ4tR8wL1nB6yH3jD5fG0sAc";
    private static final String GOOD_TOO = "u4Wc7eN1oK9bT5rM2xV8qJ6hP3zY0lFd";

    /** .env.example is public, so none of its values may ever work as a secret. */
    @Test
    void noSecretInTheExampleFileIsAccepted() throws IOException {
        Map<String, String> example = new HashMap<>();
        for (String line : Files.readAllLines(Path.of("../../.env.example"))) {
            if (!line.startsWith("#") && line.contains("=")) {
                example.put(line.substring(0, line.indexOf('=')), line.substring(line.indexOf('=') + 1));
            }
        }
        for (var key : Map.of("otp.hmac-key", "OTP_HMAC_KEY", "pin.pepper", "PIN_PEPPER", "pin.otp-hmac-key", "PIN_OTP_HMAC_KEY",
                "kyc.encryption-key", "KYC_ENCRYPTION_KEY").entrySet()) {
            assertThat(example).containsKey(key.getValue());
            assertThat(problems(Map.of(key.getKey(), example.get(key.getValue())))).as(key.getValue()).hasSize(1);
        }
    }

    @Test
    void goodSecretsAreAccepted() {
        assertThat(problems(Map.of("pin.pepper", GOOD, "otp.hmac-key", GOOD_TOO, "stripe.secret-key", ""))).isEmpty();
    }

    @Test
    void emptyShortRepeatedAndNotRandomSecretsAreRefused() {
        assertThat(problems(Map.of("otp.hmac-key", " "))).containsExactly("OTP_HMAC_KEY is not set");
        assertThat(problems(Map.of("pin.pepper", "p9Xk2vQ7"))).containsExactly("PIN_PEPPER is shorter than 32 bytes");
        assertThat(problems(Map.of("otp.hmac-key", "ab".repeat(20)))).containsExactly("OTP_HMAC_KEY is not random");
        assertThat(problems(Map.of("pin.pepper", GOOD, "otp.hmac-key", GOOD))).singleElement().asString().contains("is the same as");
    }

    @Test
    void aPlaceholderFromAProviderIsRefusedAndAnEmptyOneMeansNotUsed() {
        assertThat(problems(Map.of("stripe.webhook-secret", "whsec_xxx"))).containsExactly("STRIPE_WEBHOOK_SECRET is still a placeholder");
        assertThat(problems(Map.of("stripe.webhook-secret", "whsec_9f3kQ2", "payout.monnify.api-key", ""))).isEmpty();
    }

    @Test
    void serviceKeysMustBeValidAndMatch() {
        Map<String, String> good = Map.of("internal-auth.private-key", TestServiceKeys.WALLET,
                "internal-auth.public-keys", TestServiceKeys.PUBLIC_KEYS, "internal-auth.subject", "wallet-service");
        assertThat(problems(good)).isEmpty();
        assertThat(problems(Map.of("internal-auth.private-key", ""))).containsExactly("INTERNAL_PRIVATE_KEY is not set");
        assertThat(problems(Map.of("internal-auth.private-key", "abc"))).containsExactly("INTERNAL_PRIVATE_KEY is not a valid P-256 private key");
        assertThat(problems(Map.of("internal-auth.public-keys", "wallet-service=")))
                .containsExactly("INTERNAL_PUBLIC_KEYS has no valid P-256 public key for wallet-service");
        Map<String, String> wrongPair = new HashMap<>(good);
        wrongPair.put("internal-auth.private-key", TestServiceKeys.PAYMENT);
        assertThat(problems(wrongPair)).containsExactly("INTERNAL_PRIVATE_KEY does not match the public key of wallet-service");
        String wallet = TestServiceKeys.PUBLIC_KEYS.split("wallet-service=")[1].split(",")[0];
        assertThat(problems(Map.of("internal-auth.public-keys", "a=" + wallet + ",b=" + wallet)))
                .containsExactly("INTERNAL_PUBLIC_KEYS has the same key for a and b");
        assertThat(SecretRules.problems(good::get, true)).containsExactly(
                "INTERNAL_PRIVATE_KEY is a public test key", "INTERNAL_PUBLIC_KEYS has a public test key");
    }

    @Test
    void theLoginKeysMustBeValidAndMatch() {
        Map<String, String> auth = Map.of("auth.private-key", TestServiceKeys.LOGIN, "auth.public-key", TestServiceKeys.LOGIN_PUBLIC);
        assertThat(problems(auth)).isEmpty();
        assertThat(problems(Map.of("auth.public-key", TestServiceKeys.LOGIN_PUBLIC))).isEmpty();
        assertThat(problems(Map.of("auth.private-key", "", "auth.public-key", "")))
                .containsExactly("LOGIN_PRIVATE_KEY is not set", "LOGIN_PUBLIC_KEY is not set");
        assertThat(problems(Map.of("auth.public-key", TestServiceKeys.LOGIN))).containsExactly("LOGIN_PUBLIC_KEY is not a valid P-256 public key");
        assertThat(problems(Map.of("auth.private-key", TestServiceKeys.WALLET, "auth.public-key", TestServiceKeys.LOGIN_PUBLIC)))
                .containsExactly("LOGIN_PRIVATE_KEY does not match LOGIN_PUBLIC_KEY");
        assertThat(SecretRules.problems(auth::get, true))
                .containsExactly("LOGIN_PRIVATE_KEY is a public test key", "LOGIN_PUBLIC_KEY is a public test key");
    }

    @Test
    void theDatabasePasswordIsCheckedOnlyInProduction() {
        Map<String, String> settings = Map.of("spring.datasource.password", "root");
        assertThat(SecretRules.problems(settings::get, false)).isEmpty();
        assertThat(SecretRules.problems(settings::get, true)).hasSize(1);
    }

    @Test
    void rootIsRefusedAsTheDatabaseUserInProduction() {
        Map<String, String> settings = Map.of("spring.datasource.username", "root", "spring.datasource.password", GOOD);
        assertThat(SecretRules.problems(settings::get, false)).isEmpty();
        assertThat(SecretRules.problems(settings::get, true)).singleElement().asString().startsWith("MYSQL_USER is root");
        assertThat(SecretRules.problems(Map.of("spring.datasource.username", "auth_svc", "spring.datasource.password", GOOD)::get, true)).isEmpty();
    }

    @Test
    void aServiceDoesNotStartAndTheMessageNeverShowsTheValue() {
        ApplicationContextRunner service = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SecretCheckAutoConfiguration.class));
        service.withPropertyValues("otp.hmac-key=" + GOOD).run(context -> assertThat(context).hasNotFailed());
        service.withPropertyValues("otp.hmac-key=change-me-value-that-must-stay-private-0123").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasMessageContaining("OTP_HMAC_KEY is still a placeholder")
                    .hasMessageNotContaining("stay-private");
        });
    }

    private static List<String> problems(Map<String, String> settings) {
        return SecretRules.problems(settings::get, false);
    }
}
