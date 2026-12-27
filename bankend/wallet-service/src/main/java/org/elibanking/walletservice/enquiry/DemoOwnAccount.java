package org.elibanking.walletservice.enquiry;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * For the public demo only. A withdrawal must go to an account in the customer's own name, but the simulated banks answer only made-up
 * names. So one account number at a simulated bank ({@code DEMO_OWN_ACCOUNT}, as bank code and number, such as 001:0123456785) belongs to
 * whoever asks. The name check of a withdrawal does not change.
 *
 * <p>It is empty by default. The service refuses to start with it under the {@code prod} profile, or with a real payout provider.
 */
@Component
public class DemoOwnAccount {

    private final String account;

    public DemoOwnAccount(@Value("${wallet.name-enquiry.demo-own-account:}") String account,
                          @Value("${payout.provider:simulator}") String payoutProvider, Environment environment) {
        this.account = account.trim();
        if (!this.account.isEmpty()
                && (!"simulator".equalsIgnoreCase(payoutProvider.trim()) || environment.acceptsProfiles(Profiles.of("prod")))) {
            throw new IllegalStateException("DEMO_OWN_ACCOUNT works only with PAYOUT_PROVIDER=simulator, and never in production");
        }
    }

    boolean is(String bankCode, String accountNumber) {
        return !account.isEmpty() && account.equals(bankCode + ":" + accountNumber);
    }
}
