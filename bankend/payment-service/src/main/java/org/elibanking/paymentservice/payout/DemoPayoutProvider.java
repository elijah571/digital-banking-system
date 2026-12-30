package org.elibanking.paymentservice.payout;

import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * For the public demo: the simulated banks and the sandbox of a real provider, side by side. The simulated ones are needed because a
 * withdrawal must go to an account in the customer's own name, and because staff always need a payout to decide on.
 *
 * <p>The name check answers with the whole name, as in every bank app: the sender must see who gets the money. The provider is asked
 * again before the payout, so nothing goes to an account that changed hands.
 */
@Slf4j
final class DemoPayoutProvider implements PayoutProvider {

    private final PayoutProvider sandbox;
    private final PayoutProvider simulator;
    private final Set<String> simulatedBanks;

    DemoPayoutProvider(PayoutProvider sandbox, PayoutProvider simulator) {
        this.sandbox = sandbox;
        this.simulator = simulator;
        this.simulatedBanks = simulator.listBanks().stream().map(Bank::code).collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public String getProviderName() {
        return sandbox.getProviderName();
    }

    /** The demo must still work when the sandbox does not, so then only the simulated banks are left. */
    @Override
    public List<Bank> listBanks() {
        List<Bank> banks = new ArrayList<>(simulator.listBanks());
        try {
            sandbox.listBanks().stream().filter(bank -> !simulatedBanks.contains(bank.code())).forEach(banks::add);
        } catch (RuntimeException down) {
            log.warn("The banks of {} are not available: {}", sandbox.getProviderName(), down.getClass().getSimpleName());
        }
        return List.copyOf(banks);
    }

    @Override
    public Resolution resolveAccount(String bankCode, String accountNumber) {
        if (simulatedBanks.contains(bankCode)) return simulator.resolveAccount(bankCode, accountNumber);
        return sandbox.resolveAccount(bankCode, accountNumber);
    }

    @Override
    public SendResult send(String key, BigDecimal amount, String bankCode, String accountNumber, String accountName, String narration) {
        if (simulatedBanks.contains(bankCode)) {
            return named(simulator.send(key, amount, bankCode, accountNumber, accountName, narration), simulator);
        }
        Resolution holder = sandbox.resolveAccount(bankCode, accountNumber);
        // The account is not there any more, or it is another person than the customer saw: nothing was sent, so the money goes back.
        if (holder.outcome() == Outcome.NOT_FOUND || holder.outcome() == Outcome.FOUND && !sameName(holder.accountName(), accountName)) {
            return new SendResult(null, SendStatus.FAILED, sandbox.getProviderName());
        }
        if (holder.outcome() != Outcome.FOUND) throw new IllegalStateException("the account name is not available right now");
        return named(sandbox.send(key, amount, bankCode, accountNumber, holder.accountName(), narration), sandbox);
    }

    @Override
    public PayoutStatus getStatus(String key) {
        return getStatusDetails(key).status();
    }

    @Override
    public StatusResult getStatusDetails(String key) {
        StatusResult simulated = simulator.getStatusDetails(key);
        return simulated.status() == PayoutStatus.NOT_FOUND ? sandbox.getStatusDetails(key) : simulated;
    }

    @Override
    public StatusResult checkStatus(String key, String providerName) {
        if (simulator.getProviderName().equalsIgnoreCase(providerName)) return simulator.getStatusDetails(key);
        if (sandbox.getProviderName().equalsIgnoreCase(providerName)) return sandbox.getStatusDetails(key);
        return getStatusDetails(key);
    }

    private static SendResult named(SendResult result, PayoutProvider provider) {
        return new SendResult(result.providerRef(), result.status(), provider.getProviderName());
    }

    /** The demo used to save only a part of the name (ELIJAH P***), and a payout from then can still wait for an approval. */
    private static boolean sameName(String holder, String saved) {
        return holder.equals(saved) || hide(holder).equals(saved);
    }

    /** ELIJAH PETER becomes ELIJAH P***. */
    private static String hide(String name) {
        String[] words = name.trim().split("\\s+");
        StringBuilder hidden = new StringBuilder(words.length == 1 ? words[0].substring(0, 1) + "***" : words[0]);
        for (int i = 1; i < words.length; i++) hidden.append(' ').append(words[i], 0, 1).append("***");
        return hidden.toString();
    }
}
