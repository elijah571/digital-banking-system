package org.elibanking.paymentservice.payout;

import com.stripe.Stripe;
import org.elibanking.paymentservice.stripe.StripeIntents;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * MANUAL, live sandbox exercise of the real payout adapters against the real Flutterwave + Monnify sandboxes.
 * NEVER runs in CI / the normal build: it is gated on LIVE_SANDBOX=true and makes real outbound HTTP calls (and,
 * where the sandbox allows it, a real sandbox disbursement). It uses the SAME adapter code and the SAME RestClient
 * wiring as production (via {@link PayoutProviderConfiguration}).
 *
 * Run (credentials come from the environment — bankend/.env):
 *   LIVE_SANDBOX=true FLUTTERWAVE_SECRET_KEY=... MONNIFY_API_KEY=... ... \
 *     ./mvnw -q -Dtest=LiveSandboxPayoutManualTest test
 *
 * Optional overrides for the destination test account (defaults are common provider test values):
 *   FLW_TEST_BANK / FLW_TEST_ACCOUNT / MON_TEST_BANK / MON_TEST_ACCOUNT / PAYOUT_TEST_AMOUNT
 */
@EnabledIfEnvironmentVariable(named = "LIVE_SANDBOX", matches = "true")
class LiveSandboxPayoutManualTest {

    private static String env(String name, String dflt) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? dflt : v;
    }

    private static final BigDecimal AMOUNT = new BigDecimal(env("PAYOUT_TEST_AMOUNT", "100"));

    @FunctionalInterface
    interface Step {
        void run() throws Exception;
    }

    private static void step(String label, Step body) {
        try {
            body.run();
        } catch (Exception e) {
            System.out.printf("  [FAIL] %-22s -> %s: %s%n", label, e.getClass().getSimpleName(),
                    e.getMessage() == null ? "" : e.getMessage().replaceAll("\\s+", " ").trim());
        }
    }

    @Test
    void flutterwaveSandboxPayoutJourney() {
        String secret = env("FLUTTERWAVE_SECRET_KEY", "");
        String baseUrl = env("FLUTTERWAVE_BASE_URL", "https://api.flutterwave.com/v3");
        assertFalse(secret.isBlank(), "FLUTTERWAVE_SECRET_KEY must be set");

        RestClient client = PayoutProviderConfiguration.flutterwaveClient(RestClient.builder(), secret, baseUrl);
        FlutterwavePayoutProvider flw = new FlutterwavePayoutProvider(client);
        String bank = env("FLW_TEST_BANK", "044");          // Access Bank (Flutterwave test)
        String account = env("FLW_TEST_ACCOUNT", "0690000040");
        String key = "out-" + ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);

        System.out.println("\n================ FLUTTERWAVE SANDBOX (primary rail) ================");
        step("listBanks", () -> {
            List<PayoutProvider.Bank> banks = flw.listBanks();
            assertFalse(banks.isEmpty(), "bank list empty");
            System.out.printf("  [OK]   listBanks            -> %d banks (e.g. %s / %s)%n",
                    banks.size(), banks.get(0).name(), banks.get(0).code());
        });
        final String[] holder = {null};
        step("resolveAccount", () -> {
            PayoutProvider.Resolution r = flw.resolveAccount(bank, account);
            holder[0] = r.accountName();
            System.out.printf("  [OK]   resolveAccount(%s/%s) -> %s %s%n", bank, account, r.outcome(),
                    r.accountName() == null ? "" : "(" + r.accountName() + ")");
        });
        step("send (transfer)", () -> {
            PayoutProvider.SendResult s = flw.send(key, AMOUNT, bank, account,
                    holder[0] == null ? "Test Account" : holder[0], "Live sandbox payout test");
            System.out.printf("  [OK]   send %s NGN          -> status=%s ref=%s%n", AMOUNT, s.status(), s.providerRef());
        });
        step("getStatus", () -> {
            PayoutProvider.StatusResult st = flw.getStatusDetails(key);
            System.out.printf("  [OK]   getStatus            -> %s amount=%s %s%n",
                    st.status(), st.amount(), st.currency() == null ? "" : st.currency());
        });
    }

    @Test
    void monnifySandboxPayoutJourney() {
        String apiKey = env("MONNIFY_API_KEY", "");
        String secretKey = env("MONNIFY_SECRET_KEY", "");
        String baseUrl = env("MONNIFY_BASE_URL", "https://sandbox.monnify.com");
        String source = env("MONNIFY_SOURCE_ACCOUNT_NUMBER", "");
        assertFalse(apiKey.isBlank() || secretKey.isBlank(), "MONNIFY_API_KEY/SECRET_KEY must be set");

        RestClient tokenClient = RestClient.builder().baseUrl(baseUrl).defaultHeader("Accept", "application/json").build();
        MonnifyTokenManager tokens = new MonnifyTokenManager(tokenClient, apiKey, secretKey);
        RestClient client = RestClient.builder().baseUrl(baseUrl).defaultHeader("Accept", "application/json")
                .defaultHeader("User-Agent", "EliBanking-Payment-Service/1.0").build();

        System.out.println("\n================ MONNIFY SANDBOX (fallback rail) ================");
        step("auth/token", () -> {
            String t = tokens.getToken();
            assertNotNull(t);
            assertFalse(t.isBlank());
            System.out.printf("  [OK]   auth login           -> token acquired (len=%d)%n", t.length());
        });

        MonnifyPayoutProvider mon = new MonnifyPayoutProvider(client, tokens, source.isBlank() ? "0000000000" : source);
        String bank = env("MON_TEST_BANK", "057");          // Zenith (Monnify sandbox)
        String account = env("MON_TEST_ACCOUNT", "2085886393");
        String key = "out-" + ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);

        step("listBanks", () -> {
            List<PayoutProvider.Bank> banks = mon.listBanks();
            System.out.printf("  [OK]   listBanks            -> %d banks%n", banks.size());
        });
        final String[] holder = {null};
        step("resolveAccount", () -> {
            PayoutProvider.Resolution r = mon.resolveAccount(bank, account);
            holder[0] = r.accountName();
            System.out.printf("  [OK]   resolveAccount(%s/%s) -> %s %s%n", bank, account, r.outcome(),
                    r.accountName() == null ? "" : "(" + r.accountName() + ")");
        });
        step("send (disbursement)", () -> {
            PayoutProvider.SendResult s = mon.send(key, AMOUNT, bank, account,
                    holder[0] == null ? "Test Account" : holder[0], "Live sandbox payout test");
            System.out.printf("  [OK]   send %s NGN          -> status=%s ref=%s%n", AMOUNT, s.status(), s.providerRef());
        });
        step("getStatus", () -> {
            PayoutProvider.StatusResult st = mon.getStatusDetails(key);
            System.out.printf("  [OK]   getStatus            -> %s amount=%s %s%n",
                    st.status(), st.amount(), st.currency() == null ? "" : st.currency());
        });
    }

    @Test
    void stripeDepositIntentJourney() {
        String secret = env("STRIPE_SECRET_KEY", "");
        assertFalse(secret.isBlank(), "STRIPE_SECRET_KEY must be set");
        Stripe.apiKey = secret;
        StripeIntents intents = new StripeIntents();
        String depositId = "live-" + ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);

        System.out.println("\n================ STRIPE SANDBOX (deposit / card) ================");
        final StripeIntents.Created[] created = {null};
        step("create intent", () -> {
            created[0] = intents.create(depositId, 1_000_000L, "NGN");   // 10,000.00 NGN in kobo (above Stripe's ~$0.50 minimum)
            assertNotNull(created[0].paymentIntentId());
            System.out.printf("  [OK]   create PaymentIntent -> id=%s clientSecret=%s%n",
                    created[0].paymentIntentId(), created[0].clientSecret() != null ? "present" : "null");
        });
        step("retrieve + verify", () -> {
            com.stripe.model.PaymentIntent pi = com.stripe.model.PaymentIntent.retrieve(created[0].paymentIntentId());
            System.out.printf("  [OK]   retrieve intent      -> amount=%d %s status=%s depositId=%s%n",
                    pi.getAmount(), pi.getCurrency(), pi.getStatus(), pi.getMetadata().get("depositId"));
        });
        step("cancel (cleanup)", () -> {
            if (created[0] != null) {
                StripeIntents.Cancelled c = intents.cancel(created[0].paymentIntentId());
                System.out.printf("  [OK]   cancel intent        -> %s%n", c.status());
            }
        });
    }
}
