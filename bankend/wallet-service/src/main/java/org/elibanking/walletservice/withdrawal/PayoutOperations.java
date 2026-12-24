package org.elibanking.walletservice.withdrawal;

import org.elibanking.common.security.AdminRbac;
import org.elibanking.walletservice.exception.RequestRefusedException;
import org.elibanking.walletservice.payout.OutboundPayout;
import org.elibanking.walletservice.payout.OutboundPayoutRepository;
import org.elibanking.walletservice.payout.PayoutState;
import org.elibanking.walletservice.security.Caller;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * What staff can do with a payout in manual review: refund it, or send it again. Both are safe only when the money did not leave, and a
 * payout can be in review after a send whose answer was lost. So every provider is asked first (MONEY-1). When one of them paid it, the
 * payout is completed instead. When one of them is unsure or does not answer, nothing changes.
 */
@Service
public class PayoutOperations {

    private final OutboundPayoutRepository payouts;
    private final PayoutProcessor processor;
    private final WithdrawalService withdrawals;

    public PayoutOperations(OutboundPayoutRepository payouts, PayoutProcessor processor, WithdrawalService withdrawals) {
        this.payouts = payouts;
        this.processor = processor;
        this.withdrawals = withdrawals;
    }

    public void cancelAndRefund(Caller operator, long id, String reason) {
        requireNotPaid(operator, id);
        withdrawals.cancelForOperations(operator, id, reason);
    }

    public void reroute(Caller operator, long id, String provider) {
        requireNotPaid(operator, id);
        withdrawals.rerouteForOperations(operator, id, provider);
    }

    private void requireNotPaid(Caller operator, long id) {
        if (operator == null || !operator.hasPermission(AdminRbac.PAYOUTS_APPROVE)) {
            throw new RequestRefusedException(HttpStatus.FORBIDDEN, "Payout operations permission is required");
        }
        OutboundPayout payout = payouts.findById(id)
                .orElseThrow(() -> new RequestRefusedException(HttpStatus.NOT_FOUND, "Payout not found"));
        if (payout.getState() != PayoutState.REQUIRES_MANUAL_REVIEW) {
            throw new RequestRefusedException(HttpStatus.CONFLICT, "This payout is not in manual review");
        }
        if (payout.getUserId().equals(operator.userId())) {
            throw new RequestRefusedException(HttpStatus.FORBIDDEN, "This is your own payout, so another person must decide");
        }
        switch (processor.checkEveryProvider(id)) {
            case NOT_PAID -> {
                // Safe to go on.
            }
            case PAID -> throw new RequestRefusedException(HttpStatus.CONFLICT,
                    "The provider already paid this payout. It is now completed, and it must not be refunded or sent again");
            case UNSURE -> throw new RequestRefusedException(HttpStatus.CONFLICT,
                    "The provider is still working on this payout, or its record does not match ours. Try again later");
        }
    }
}
