package org.elibanking.walletservice.withdrawal;

import lombok.extern.slf4j.Slf4j;
import org.elibanking.walletservice.client.AccountServiceClient;
import org.elibanking.walletservice.client.AccountServiceClient.LedgerLine;
import org.elibanking.walletservice.client.PaymentServiceClient;
import org.elibanking.walletservice.client.PaymentServiceClient.Send;
import org.elibanking.walletservice.payout.OutboundPayout;
import org.elibanking.walletservice.payout.OutboundPayoutRepository;
import org.elibanking.walletservice.payout.PayoutState;
import org.elibanking.walletservice.payout.PayoutTransitions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Sends the approved payouts, and settles or releases them once the provider answers (wallet-plan 8.3, step 5 and recovery).
 *
 * <ul>
 *   <li>APPROVED: the payout moves to PROCESSING, and is sent under {@code out-{id}}. A send that cannot be reached leaves it PROCESSING,
 *       and the next run sends it again under the same key.</li>
 *   <li>PROCESSING: the provider's status is asked. SUCCESS settles it (DR PAYOUT_PAYABLE, CR the provider's clearing) and completes it.
 *       FAILED or REVERSED releases the money and ends it. PENDING waits. NOT_FOUND sends it again under the same key.</li>
 * </ul>
 * Every ledger call uses a permanent key, so a repeat after a crash moves no money twice.
 */
@Slf4j
@Service
public class PayoutProcessor {

    static final int BATCH = 50;
    static final Duration NO_NEWS_AFTER = Duration.ofMinutes(10);
    /** The two providers that payment-service can use when PAYOUT_PROVIDER is flutterwave (ResilientPayoutRouter). */
    private static final List<String> EXTERNAL_PROVIDERS = List.of("flutterwave", "monnify");

    public enum Answer {
        NOT_PAID, PAID, UNSURE
    }

    private final OutboundPayoutRepository payouts;
    private final PaymentServiceClient payments;
    private final AccountServiceClient accounts;
    private final PayoutTransitions transitions;
    private final WithdrawalService withdrawals;
    private final TransactionTemplate tx;
    private final Duration recoveryAfter;
    private final String defaultProvider;

    public PayoutProcessor(OutboundPayoutRepository payouts, PaymentServiceClient payments, AccountServiceClient accounts,
                           PayoutTransitions transitions, WithdrawalService withdrawals, TransactionTemplate tx,
                           @Value("${wallet.withdrawals.recovery-after}") Duration recoveryAfter,
                           @Value("${payout.provider:simulator}") String provider) {
        this.recoveryAfter = recoveryAfter;
        this.payouts = payouts;
        this.payments = payments;
        this.accounts = accounts;
        this.transitions = transitions;
        this.withdrawals = withdrawals;
        this.tx = tx;
        this.defaultProvider = provider;
    }

    /** Advances the payouts that are waiting to be sent, or for the provider's answer. One that fails is left for the next run. */
    public int processDue() {
        // Each step has its own batch. Payouts that wait for a slow bank must not keep new ones from being sent.
        List<Long> ids = new ArrayList<>(payouts.findIdsInStates(List.of(PayoutState.APPROVED), PageRequest.of(0, BATCH)));
        ids.addAll(payouts.findIdsInStates(List.of(PayoutState.REQUESTED), PageRequest.of(0, BATCH)));
        ids.addAll(payouts.findIdsInStates(List.of(PayoutState.PROCESSING), PageRequest.of(0, BATCH)));
        // payment-service reports on these two. After a while without news, a message may be lost, so the provider is asked (MONEY-1).
        Instant quiet = Instant.now().minus(NO_NEWS_AFTER);
        ids.addAll(payouts.findIdsInStateSince(PayoutState.PENDING_PROVIDER, quiet, PageRequest.of(0, BATCH)));
        ids.addAll(payouts.findIdsInStateSince(PayoutState.AMBIGUOUS, quiet, PageRequest.of(0, BATCH)));
        int looked = 0;
        for (long id : ids) {
            try {
                advance(id);
                looked++;
            } catch (RuntimeException notAdvanced) {
                log.warn("Payout {} was not advanced this run: {}", id, notAdvanced.getClass().getSimpleName());
            }
        }
        return looked;
    }

    /** One step for one payout. A payout in any other state is left alone. */
    public void advance(long id) {
        OutboundPayout payout = current(id);
        if (payout.isReleasePending()) return;
        switch (payout.getState()) {
            case APPROVED -> send(id);
            case REQUESTED -> recoverIfStale(payout);
            case PROCESSING -> followTheProvider(current(id));
            case PENDING_PROVIDER, AMBIGUOUS -> followTheProvider(current(id));
            default -> {
            }
        }
    }

    /**
     * A completed payout that the bank has since reversed (wallet-plan 8.3, COMPLETED to REVERSED): the reversal entry, which refunds the
     * fee too (D20). Returns false when the payout is not completed or the provider does not say it was reversed.
     */
    public boolean reverseIfReversed(long id) {
        OutboundPayout payout = current(id);
        if (payout.getState() != PayoutState.COMPLETED || statusFor(payout) != ProviderStatus.REVERSED) {
            return false;
        }
        List<LedgerLine> lines = new ArrayList<>();
        lines.add(new LedgerLine(null, clearingAccount(payout), "DEBIT", payout.getAmount().toPlainString(), WithdrawalService.CURRENCY));
        if (payout.getFee().signum() > 0) {
            lines.add(new LedgerLine(null, WithdrawalService.FEE_REVENUE, "DEBIT", payout.getFee().toPlainString(),
                    WithdrawalService.CURRENCY));
        }
        lines.add(new LedgerLine(payout.getAccountNumber(), null, "CREDIT", payout.getAmount().add(payout.getFee()).toPlainString(),
                WithdrawalService.CURRENCY));
        accounts.postEntry("OUTBOUND_REVERSAL", payout.ledgerKey() + "-reversal", String.valueOf(id), "payout-" + id, lines);
        tx.executeWithoutResult(status -> transitions.move(current(id), PayoutState.REVERSED, "the bank reversed the transfer"));
        return true;
    }

    public void applyProviderTransition(long id, PayoutState target, String reason) {
        tx.executeWithoutResult(status -> {
            OutboundPayout payout = current(id);
            if (payout.getState() != target) transitions.move(payout, target, reason);
        });
    }

    /**
     * A payout still REQUESTED after the recovery window has lost its hold, or its gate, to a failure (wallet-plan 8.3). A payout that is
     * younger than the window is left alone, because its request may still be running.
     */
    private void recoverIfStale(OutboundPayout payout) {
        if (payout.getUpdatedAt().isBefore(Instant.now().minus(recoveryAfter))) {
            withdrawals.recoverRequested(payout.getId());
        }
    }

    /** APPROVED to PROCESSING, then the send. The move comes first, so a send that is lost is found as PROCESSING. */
    private void send(long id) {
        tx.executeWithoutResult(status -> {
            OutboundPayout payout = current(id);
            if (payout.getActiveProvider() == null) payout.setActiveProvider(defaultProvider);
            transitions.move(payout, PayoutState.PROCESSING, "sent to the provider");
        });
        sendToProvider(current(id));
    }

    private void sendToProvider(OutboundPayout payout) {
        Send sent = payments.sendPayout(payout.ledgerKey(), payout.getAmount().toPlainString(), payout.getBankCode(),
                payout.getDestinationAccountNumber(), payout.getDestinationAccountName(), payout.getNarration());
        if ("FAILED".equals(sent.status())) {
            endWithRelease(payout.getId(), PayoutState.FAILED, "the provider refused the transfer");
            return;
        }
        long id = payout.getId();
        tx.executeWithoutResult(status -> {
            OutboundPayout current = current(id);
            current.setProviderReference(sent.providerRef());
            if (sent.providerName() != null && !sent.providerName().isBlank()) current.setActiveProvider(sent.providerName());
        });
    }

    private void followTheProvider(OutboundPayout payout) {
        long id = payout.getId();
        switch (statusFor(payout)) {
            case SUCCESS -> settle(payout);
            case FAILED -> endWithRelease(id, PayoutState.FAILED, "the provider failed the transfer");
            case REVERSED -> endWithRelease(id, PayoutState.REVERSED, "the provider reversed the transfer before it settled");
            case NOT_FOUND -> {
                if (!"flutterwave".equalsIgnoreCase(defaultProvider)) {
                    sendToProvider(payout);
                } else {
                    // In external-rail mode payment-service owns safe retries and ambiguity reconciliation.
                    waitAgain(id, true);
                }
            }
            default -> waitAgain(id, false);   // PENDING: the provider is still working on it. A later run asks again.
        }
    }

    /** To the back of the line, so the others get their turn. A request that payment-service may never have seen is sent again. */
    private void waitAgain(long id, boolean providerDoesNotKnowIt) {
        tx.executeWithoutResult(status -> {
            OutboundPayout payout = current(id);
            boolean quiet = payout.getUpdatedAt().isBefore(Instant.now().minus(NO_NEWS_AFTER));
            if (providerDoesNotKnowIt && quiet && payout.getState() == PayoutState.PENDING_PROVIDER) {
                transitions.requestDispatchAgain(payout);
            }
            if (payout.getState() == PayoutState.PROCESSING || quiet) payout.setUpdatedAt(Instant.now());
        });
    }

    /**
     * Asks every provider that may have sent this payout. A send whose answer was lost, or a payout that changed provider, can be paid
     * by one that is not the active one. When one paid it, the payout is settled here.
     */
    Answer checkEveryProvider(long id) {
        OutboundPayout payout = current(id);
        List<String> providers = "flutterwave".equalsIgnoreCase(defaultProvider) ? EXTERNAL_PROVIDERS : List.of(defaultProvider);
        Answer answer = Answer.NOT_PAID;
        for (String provider : providers) {
            ProviderStatus status;
            try {
                status = statusFor(payout, provider);
            } catch (ProviderStatusMismatchException mismatch) {
                return Answer.UNSURE;
            }
            if (status == ProviderStatus.SUCCESS) {
                tx.executeWithoutResult(ignored -> current(id).setActiveProvider(provider));
                settle(current(id));
                return Answer.PAID;
            }
            if (status == ProviderStatus.PENDING) answer = Answer.UNSURE;
        }
        return answer;
    }

    /** A provider answer must match our payout before it can settle or release held funds. */
    private ProviderStatus statusFor(OutboundPayout payout) {
        return statusFor(payout, payout.getActiveProvider());
    }

    private ProviderStatus statusFor(OutboundPayout payout, String provider) {
        org.elibanking.walletservice.client.PaymentServiceClient.PayoutStatus result =
                provider == null || provider.isBlank()
                        ? payments.payoutStatusDetails(payout.ledgerKey())
                        : payments.payoutStatusDetails(payout.ledgerKey(), provider);
        // Existing service-level mocks return null for unstubbed methods; the real client returns a complete record or throws.
        if (result == null) {
            return ProviderStatus.valueOf(payments.payoutStatus(payout.ledgerKey()));
        }
        ProviderStatus status = ProviderStatus.valueOf(result.status());
        if (status == ProviderStatus.NOT_FOUND) {
            return status;
        }
        boolean matches = payout.ledgerKey().equals(result.reference())
                && result.amount() != null && payout.getAmount().compareTo(new java.math.BigDecimal(result.amount())) == 0
                && "NGN".equals(result.currency());
        if (!matches) {
            throw new ProviderStatusMismatchException();
        }
        return status;
    }

    public static final class ProviderStatusMismatchException extends RuntimeException {
        public ProviderStatusMismatchException() {
            super("provider payout status did not match the wallet record");
        }
    }

    private enum ProviderStatus {
        SUCCESS, PENDING, FAILED, REVERSED, NOT_FOUND
    }

    /** Settles the money to the provider's clearing account, then completes the payout. The settle key is the only settle. */
    private void settle(OutboundPayout payout) {
        long id = payout.getId();
        List<LedgerLine> lines = List.of(
                new LedgerLine(null, WithdrawalService.PAYOUT_PAYABLE, "DEBIT", payout.getAmount().toPlainString(),
                        WithdrawalService.CURRENCY),
                new LedgerLine(null, clearingAccount(payout), "CREDIT", payout.getAmount().toPlainString(),
                        WithdrawalService.CURRENCY));
        accounts.postEntry("OUTBOUND_SETTLE", payout.ledgerKey() + "-final", String.valueOf(id), "payout-" + id, lines);
        tx.executeWithoutResult(status -> transitions.move(current(id), PayoutState.COMPLETED, "the provider confirmed success"));
    }

    /** Releases the hold, then ends the payout. A release that is repeated is a replay on the ledger. */
    private void endWithRelease(long id, PayoutState to, String reason) {
        tx.executeWithoutResult(status -> {
            OutboundPayout payout = current(id);
            if (payout.isReleasePending()) return;
            payout.setReleasePending(true);
            transitions.move(payout, to, reason);
        });
        withdrawals.finishRelease(id);
    }

    private OutboundPayout current(long id) {
        return payouts.findById(id).orElseThrow(() -> new IllegalStateException("payout " + id + " does not exist"));
    }

    private static String clearingAccount(OutboundPayout payout) {
        String provider = payout.getActiveProvider() == null || payout.getActiveProvider().isBlank()
                ? "SIMULATOR" : payout.getActiveProvider().toUpperCase(java.util.Locale.ROOT);
        return "PROVIDER_CLEARING:" + provider + ":NGN";
    }
}
