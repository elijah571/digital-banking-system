package org.elibanking.walletservice.withdrawal;

import lombok.extern.slf4j.Slf4j;
import org.elibanking.walletservice.payout.OutboundPayoutRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.core.env.Environment;
import java.time.Instant;

@Component
@Slf4j
public class PayoutReleaseRecoveryJob {
    private final OutboundPayoutRepository payouts;
    private final WithdrawalService withdrawals;
    private final Environment environment;

    public PayoutReleaseRecoveryJob(OutboundPayoutRepository payouts, WithdrawalService withdrawals, Environment environment) {
        this.payouts = payouts;
        this.withdrawals = withdrawals;
        this.environment = environment;
    }

    @Scheduled(fixedDelayString = "${wallet.payouts.release-recovery.delay-ms:60000}")
    public void recover() {
        if (!environment.getProperty("wallet.payouts.release-recovery.enabled", Boolean.class, true)) return;
        payouts.findOldReleasePendingIds(Instant.now().minusSeconds(60), PageRequest.of(0, 100)).forEach(id -> {
            try {
                withdrawals.finishRelease(id);
            } catch (RuntimeException failure) {
                log.error("Payout release recovery failed for payout {}", id, failure);
            }
        });
    }
}
