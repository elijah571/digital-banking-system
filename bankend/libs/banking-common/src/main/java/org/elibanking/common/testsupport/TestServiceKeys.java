package org.elibanking.common.testsupport;

import java.util.Map;

/**
 * Key pairs for tests only. They are public, so {@code SecretRules} refuses them in production.
 */
public final class TestServiceKeys {

    // Private keys, one for each calling service.
    public static final String TRANSACTION = "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgw3BxvccP9m3tcnomyeKeTYiKpM6+bAWtlp8N518fPgChRANCAAS0AQ9EOaAWDb5TXM5BU1A0j4LSKUKjklOf5XxbU05E/vCxGVR6tkdFJ+JsmnKO+Sv69y5XMB2gs8PHyb1w3Pwi";
    public static final String WALLET = "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgh3WaJTUyJBxOaX6bFJu2B3rq5vldZSUNROXm7k2HhnChRANCAASeL+A8zQDOaBqf23aeY+dpFDKQQMI/qniRE24gKu1LVDeD6svSuWVy5agDWSulgSfKtgW8Dp9v5tttadgweq7n";
    public static final String PAYMENT = "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgrfCkixij/X8BVo1Nn1lB0t1mkuq6tB50bp1/fPlIdwOhRANCAARNJoavkvp5kspqRtPi62Fd3m7qGm2qNKfz5NuGPKmuroEiZKv0Lo2aC3hUg/gwMGcPYSHqFa2hAobLr5coFiec";
    public static final String FRAUD = "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQg073k9f3c7PafZv2ct6PNUtNuL7eR6KM6eQ9fg8Ld+aihRANCAATbyaqXUiMVZq5a/YcpG59ySHBsk6zHgaUmoRqZVX41MzL378WVZSMhHDrQGsM874815WF4+Xz5kxSnWkzyQO7a";
    public static final String NOTIFICATION = "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgAoR+onR5kGdspNsbjWURqhBDPi9vbTtMEUCxii2mXpuhRANCAAQUeFezb2xwr9vCzCGPi1FNyYxoxvHl29EmZaZBN7OaFV5s55+Om+Ht0R4PtuEiCpEBCFv62/ZxexNaFTapCVwj";

    /** The key pair for login tokens. Only auth-service has the private one. */
    public static final String LOGIN = "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgfNaNzszZxTqZFplVUa6x60ynaeowJ2dHEHheXer7hYqhRANCAASaC81x33GBlNYxT4Ldf2Wnr9/UpqN5lLv+AMQTB6EyoWEPzOAdq161rBk48TzpR0FYHGULi6Hjr0z3YEpkCswM";
    public static final String LOGIN_PUBLIC = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEmgvNcd9xgZTWMU+C3X9lp6/f1KajeZS7/gDEEwehMqFhD8zgHatetawZOPE86UdBWBxlC4uh469M92BKZArMDA==";

    /** The public keys of all callers, as a service gets them in INTERNAL_PUBLIC_KEYS. */
    public static final String PUBLIC_KEYS = "transaction-service=MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtAEPRDmgFg2+U1zOQVNQNI+C0ilCo5JTn+V8W1NORP7wsRlUerZHRSfibJpyjvkr+vcuVzAdoLPDx8m9cNz8Ig==,"
            + "wallet-service=MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEni/gPM0Azmgan9t2nmPnaRQykEDCP6p4kRNuICrtS1Q3g+rL0rllcuWoA1krpYEnyrYFvA6fb+bbbWnYMHqu5w==,"
            + "payment-service=MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAETSaGr5L6eZLKakbT4uthXd5u6hptqjSn8+Tbhjyprq6BImSr9C6Nmgt4VIP4MDBnD2Eh6hWtoQKGy6+XKBYnnA==,"
            + "fraud-detection-service=MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE28mql1IjFWauWv2HKRufckhwbJOsx4GlJqEamVV+NTMy9+/FlWUjIRw60BrDPO+PNeVhePl8+ZMUp1pM8kDu2g==,"
            + "notification-service=MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEFHhXs29scK/bwswhj4tRTcmMaMbx5dvRJmWmQTezmhVebOefjpvh7dEeD7bhIgqRAQhb+tv2cXsTWhU2qQlcIw==";

    private static final Map<String, String> PRIVATE_KEYS = Map.of("transaction-service", TRANSACTION, "wallet-service", WALLET,
            "payment-service", PAYMENT, "fraud-detection-service", FRAUD, "notification-service", NOTIFICATION);

    private TestServiceKeys() {
    }

    /** The private key of a calling service. A name that is not a calling service gets the key of transaction-service. */
    public static String of(String service) {
        return service == null ? TRANSACTION : PRIVATE_KEYS.getOrDefault(service, TRANSACTION);
    }

    public static boolean isTestKey(String text) {
        if (PRIVATE_KEYS.containsValue(text) || text.equals(LOGIN) || text.equals(LOGIN_PUBLIC)) {
            return true;
        }
        for (String entry : PUBLIC_KEYS.split(",")) {
            if (text.contains(entry.substring(entry.indexOf('=') + 1))) {
                return true;
            }
        }
        return false;
    }
}
