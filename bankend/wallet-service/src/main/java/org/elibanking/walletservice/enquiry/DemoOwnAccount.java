package org.elibanking.walletservice.enquiry;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

/**
 * For the public demo only. A withdrawal must go to an account in the customer's own name, but the simulated banks answer only made-up
 * names. So one account number at a simulated bank ({@code DEMO_OWN_ACCOUNT}, as bank code and number, such as 001:0123456785) belongs to
 * whoever asks. The name check of a withdrawal does not change.
 *
 * <p>It is empty by default. The service refuses to start with it under the {@code prod} profile. With Monnify,
 * payment-service keeps the simulated banks beside the sandbox (DemoPayoutProvider), and outside of {@code prod} it accepts only the sandbox.
 */
@Component
public class DemoOwnAccount {

    private final String account;

    public DemoOwnAccount(@Value("${wallet.name-enquiry.demo-own-account:}") String account,
                          @Value("${payout.provider:simulator}") String payoutProvider, Environment environment) {
        this.account = account.trim();
        if (!this.account.isEmpty()
                && (!Set.of("simulator", "monnify").contains(payoutProvider.trim().toLowerCase(Locale.ROOT))
                || environment.acceptsProfiles(Profiles.of("prod")))) {
            throw new IllegalStateException("DEMO_OWN_ACCOUNT works only with simulated banks, and never in production");
        }
    }

    boolean is(String bankCode, String accountNumber) {
        return !account.isEmpty() && account.equals(bankCode + ":" + accountNumber);
    }
}
