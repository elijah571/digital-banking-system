package org.elibanking.common.security;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * The rules for the secrets a service holds. A length check alone is not enough: the placeholders in {@code .env.example} are longer
 * than 32 bytes, and they are public. A problem names the setting, and never shows its value.
 */
public final class SecretRules {

    static final int MIN_BYTES = 32;
    private static final int MIN_DIFFERENT_CHARACTERS = 8;

    /** Keys that we make ourselves. Each must be long and random, and no two may be the same. */
    private static final Map<String, String> OWN_KEYS = ordered(
            "auth.jwt-secret", "JWT_SECRET",
            "internal-auth.jwt-secret", "INTERNAL_JWT_SECRET",
            "otp.hmac-key", "OTP_HMAC_KEY",
            "pin.pepper", "PIN_PEPPER",
            "pin.otp-hmac-key", "PIN_OTP_HMAC_KEY");

    /** Secrets that a provider gives us. Empty means "not used". A placeholder is refused: anyone could sign a webhook with it. */
    private static final Map<String, String> PROVIDER_SECRETS = ordered(
            "stripe.secret-key", "STRIPE_SECRET_KEY",
            "stripe.webhook-secret", "STRIPE_WEBHOOK_SECRET",
            "payout.flutterwave.secret-key", "FLUTTERWAVE_SECRET_KEY",
            "payout.flutterwave.webhook-secret", "FLUTTERWAVE_WEBHOOK_SECRET",
            "payout.flutterwave.encryption-key", "FLUTTERWAVE_ENCRYPTION_KEY",
            "payout.monnify.api-key", "MONNIFY_API_KEY",
            "payout.monnify.secret-key", "MONNIFY_SECRET_KEY",
            "payout.monnify.webhook-secret", "MONNIFY_WEBHOOK_SECRET",
            "spring.mail.password", "SMTP_PASSWORD");

    private static final String DATABASE_PASSWORD = "spring.datasource.password";

    private SecretRules() {
    }

    /**
     * Every problem with the settings that this service has. {@code settings} gives the value of a property, or null when the service
     * does not have it. In production the database password is checked too. In development it is "root" on purpose.
     */
    public static List<String> problems(UnaryOperator<String> settings, boolean production) {
        List<String> problems = new ArrayList<>();
        Map<String, String> seen = new LinkedHashMap<>();
        OWN_KEYS.forEach((property, name) -> {
            String value = settings.apply(property);
            if (value == null) {
                return; // this service does not use it
            }
            if (value.isBlank()) {
                problems.add(name + " is not set");
            } else if (isPlaceholder(value)) {
                problems.add(name + " is still a placeholder");
            } else if (value.getBytes(StandardCharsets.UTF_8).length < MIN_BYTES) {
                problems.add(name + " is shorter than " + MIN_BYTES + " bytes");
            } else if (value.chars().distinct().count() < MIN_DIFFERENT_CHARACTERS) {
                problems.add(name + " is not random");
            } else {
                String other = seen.putIfAbsent(value, name);
                if (other != null) {
                    problems.add(name + " is the same as " + other);
                }
            }
        });
        PROVIDER_SECRETS.forEach((property, name) -> {
            String value = settings.apply(property);
            if (value != null && !value.isBlank() && isPlaceholder(value)) {
                problems.add(name + " is still a placeholder");
            }
        });
        String database = settings.apply(DATABASE_PASSWORD);
        if (production && database != null
                && (database.isBlank() || database.equalsIgnoreCase("root") || isPlaceholder(database))) {
            problems.add("MYSQL_PASSWORD is empty, a default or a placeholder");
        }
        return problems;
    }

    static boolean isPlaceholder(String value) {
        String text = value.trim().toLowerCase(Locale.ROOT);
        return text.startsWith("change-me") || text.startsWith("changeme") || text.startsWith("change_me")
                || text.startsWith("replace-with") || text.startsWith("replace-me") || text.startsWith("your-")
                || text.startsWith("<") || text.endsWith("xxx");
    }

    private static Map<String, String> ordered(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return map;
    }
}
