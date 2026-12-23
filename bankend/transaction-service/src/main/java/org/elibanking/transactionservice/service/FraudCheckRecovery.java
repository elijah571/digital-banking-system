package org.elibanking.transactionservice.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.transactionservice.repository.TransactionRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Finds held transfers whose fraud result never came, and asks for the check again. Without this their money would stay on hold
 * forever. The fraud check answers a repeat with its first verdict, and a transfer has one final outcome, so asking again is safe.
 *
 * <p>After {@link #MAX_RETRIES} it stops and logs one ERROR that starts with STUCK_TRANSFER. It never refunds on its own: a refund
 * without a verdict could give back money that is about to be paid out.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FraudCheckRecovery {

    static final int MAX_RETRIES = 5;
    /** Longer than the retries of the fraud events themselves, which take about two minutes. */
    static final Duration FIRST_WAIT = Duration.ofMinutes(5);
    private static final int BATCH = 50;

    /**
     * Due, and with the last request already on Kafka. While the outbox still holds an unsent one, for example because Kafka is down,
     * another would only be a copy. A transfer from before the outbox existed has none at all, and is left alone.
     */
    private static final String DUE = """
             t.status = 'PROCESSING' AND t.held_at < ? AND t.fraud_check_retries <= ?
             AND (t.fraud_check_retry_at IS NULL OR t.fraud_check_retry_at <= ?)
             AND EXISTS (SELECT 1 FROM transaction_outbox o WHERE o.aggregate_id = t.id AND o.topic = ? AND o.sent_at IS NOT NULL)
             AND NOT EXISTS (SELECT 1 FROM transaction_outbox o WHERE o.aggregate_id = t.id AND o.topic = ? AND o.sent_at IS NULL)
            """;

    private final TransactionRepository transactions;
    private final TransactionalService transfers;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public void recover() {
        LocalDateTime now = LocalDateTime.now();
        List<String> due = jdbc.queryForList("SELECT t.id FROM transactions t WHERE" + DUE
                        + "ORDER BY COALESCE(t.fraud_check_retry_at, t.held_at) LIMIT " + BATCH, String.class,
                now.minus(FIRST_WAIT), MAX_RETRIES, now, TransactionalService.TRANSACTION_INITIATED_TOPIC,
                TransactionalService.TRANSACTION_INITIATED_TOPIC);
        for (String id : due) {
            try {
                recoverOne(id, now);
            } catch (RuntimeException e) {
                log.warn("Fraud-check recovery of transaction {} failed, will retry: {}", id, e.getMessage());
            }
        }
    }

    /** One step for one transfer. Two jobs at once cannot both take it: the second one finds the count already raised. */
    private void recoverOne(String id, LocalDateTime now) {
        Integer retries = jdbc.queryForObject("SELECT fraud_check_retries FROM transactions WHERE id = ?", Integer.class, id);
        if (retries == null || retries > MAX_RETRIES) {
            return;
        }
        int next = retries + 1;
        boolean last = next > MAX_RETRIES;
        boolean taken = Boolean.TRUE.equals(tx.execute(status -> {
            int changed = jdbc.update("UPDATE transactions SET fraud_check_retries = ?, fraud_check_retry_at = ?"
                            + " WHERE id = ? AND status = 'PROCESSING' AND fraud_check_retries = ?"
                            + " AND (fraud_check_retry_at IS NULL OR fraud_check_retry_at <= ?)",
                    next, last ? null : now.plus(waitAfter(next)), id, retries, now);
            if (changed == 1 && !last) {
                transfers.appendInitiated(transactions.findById(id).orElseThrow());
            }
            return changed == 1;
        }));
        if (!taken) {
            return;
        }
        if (last) {
            log.error("STUCK_TRANSFER transaction {} is held and has no fraud result after {} more requests. A person must check it.",
                    id, MAX_RETRIES);
        } else {
            log.warn("Transaction {} is held with no fraud result - asking again ({} of {})", id, next, MAX_RETRIES);
        }
    }

    /** 5, 10, 20, 40 and then 80 minutes. */
    static Duration waitAfter(int retry) {
        return FIRST_WAIT.multipliedBy(1L << (retry - 1));
    }
}
