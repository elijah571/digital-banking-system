package org.elibanking.frauddetectionservice.service;

import org.elibanking.common.web.Mask;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.frauddetectionservice.client.AccountServiceClient;
import org.elibanking.frauddetectionservice.model.FraudCheckResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.elibanking.common.events.KafkaEventEnvelope;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
@RequiredArgsConstructor
public class FraudDetectionService {

    private static final String VERIFICATION_REQUIRED_TOPIC = "transaction.verification.required";
    private static final String FRAUD_CHECK_CLEAN_RESULT_TOPIC = "fraud.check.clean";
    private static final String CLEAN = "CLEAN";
    private static final String SUSPICIOUS = "SUSPICIOUS|";
    /** Much longer than any retry or recovery, so a late repeat still finds the first verdict. */
    private static final Duration VERDICT_TTL = Duration.ofDays(7);
    private final AccountServiceClient accountServiceClient;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final RedisTemplate<String, String> redisTemplate;
    @Value("${fraud.max-transactions-per-minute}")
    private int maxTransactionPerMinute;

    @Value("${fraud.suspicious-amount-multiplier}")
    private BigDecimal suspiciousAmountMultiplier;

    @Value("${fraud.max-balance-percentage}")
    private BigDecimal maxBalancePercentage;

    /**
     * The check for a transfer. It is safe to repeat: the first verdict for a transaction is saved before it is sent, and every repeat
     * sends that same verdict. Otherwise a retry could turn a suspicious transfer clean, or an honest one suspicious.
     */
    public void checkTransaction(Map<String, Object> payload) {
        String transactionId = required(payload, "transactionId");
        String accountNumber = required(payload, "senderAccountNumber");
        BigDecimal amount = amountOf(payload);

        FraudCheckResult verdict = savedVerdict(transactionId);
        if (verdict == null) {
            verdict = decide(transactionId, accountNumber, amount);
        } else {
            log.info("Transaction {} already has a verdict - sending it again", transactionId);
        }
        publish(transactionId, accountNumber, amount, verdict);
    }

    private FraudCheckResult decide(String transactionId, String accountNumber, BigDecimal amount) {
        // The amount of a transfer is held before this event is sent, so it is already out of the balance. The rule is about the balance
        // before the transfer. Without this, half of the money looked like all of it, and all of it (balance 0) was never checked.
        BigDecimal balance = accountServiceClient.getBalance(accountNumber).add(amount);
        log.info("Checking transaction: {} account: {}", transactionId, Mask.account(accountNumber));

        boolean velocityExceeded = isOverVelocity(accountNumber, countOnce(transactionId, accountNumber));
        String average = velocityExceeded ? null : redisTemplate.opsForValue().get(averageKey(accountNumber));
        FraudCheckResult verdict = verdictOf(velocityExceeded, isOverAverage(average, amount), balance, amount);

        // Saved before the average moves. A crash in between leaves the average as it was, and the verdict stands.
        if (!Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(verdictKey(transactionId), encode(verdict), VERDICT_TTL))) {
            FraudCheckResult first = savedVerdict(transactionId);
            if (first == null) {
                throw new IllegalStateException("could not save the fraud verdict for transaction " + transactionId);
            }
            return first; // the same event was checked at the same time, and that check won
        }
        if (!velocityExceeded) {
            redisTemplate.opsForValue().set(averageKey(accountNumber), nextAverage(average, amount));
        }
        return verdict;
    }

    /** Waits for Kafka to confirm the send. If it does not, this throws, and the event is retried. */
    private void publish(String transactionId, String accountNumber, BigDecimal amount, FraudCheckResult verdict) {
        Map<String, Object> event = new HashMap<>();
        event.put("transactionId", transactionId);
        event.put("reason", verdict.getReason());
        String topic;
        if (verdict.isFraud()) {
            log.info("Suspicious activity detected - account: {} reason: {} - requesting OTP verification", Mask.account(accountNumber), verdict.getReason());
            topic = VERIFICATION_REQUIRED_TOPIC;
            event.put("accountNumber", accountNumber);
            event.put("amount", amount);
        } else {
            log.info("Transaction is clean");
            topic = FRAUD_CHECK_CLEAN_RESULT_TOPIC;
            event.put("isFraud", false);
        }
        kafkaTemplate.send(KafkaEventEnvelope.record(topic, transactionId, event)).join();
    }

    private static String required(Map<String, Object> payload, String field) {
        if (!(payload.get(field) instanceof String value) || value.isBlank()) {
            throw new InvalidFraudEventException("the event has no " + field);
        }
        return value;
    }

    private static BigDecimal amountOf(Map<String, Object> payload) {
        try {
            return new BigDecimal(String.valueOf(payload.get("amount")));
        } catch (NumberFormatException e) {
            throw new InvalidFraudEventException("the event has no valid amount");
        }
    }

    /** Adds this transaction to the account's count one time only. A repeat reads the count and does not add to it. */
    private Long countOnce(String transactionId, String accountNumber) {
        if (Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent("fraud:counted:" + transactionId, "1", VERDICT_TTL))) {
            return increaseVelocity(accountNumber);
        }
        String count = redisTemplate.opsForValue().get(velocityKey(accountNumber));
        return count == null ? null : Long.valueOf(count);
    }

    private FraudCheckResult savedVerdict(String transactionId) {
        String saved = redisTemplate.opsForValue().get(verdictKey(transactionId));
        if (saved == null) {
            return null;
        }
        return CLEAN.equals(saved) ? new FraudCheckResult(false, null)
                : new FraudCheckResult(true, saved.substring(SUSPICIOUS.length()));
    }

    private static String encode(FraudCheckResult verdict) {
        return verdict.isFraud() ? SUSPICIOUS + verdict.getReason() : CLEAN;
    }

    /**
     * The check for an outbound payout, asked by wallet-service before it sends (wallet-plan 3.5, step 3). It runs the same rules as a
     * transfer, and it counts the same velocity, so a burst of payouts is caught too. The payout is already held, as a transfer is, so
     * the amount is added back. Without this, a payout that emptied the account left a balance of zero and was never checked.
     */
    public FraudCheckResult checkWithdrawal(String accountNumber, BigDecimal amount) {
        BigDecimal balance = accountServiceClient.getBalance(accountNumber).add(amount);
        FraudCheckResult result = performFraudChecks(accountNumber, amount, balance);
        log.info("Payout fraud check - account: {} fraud: {}", Mask.account(accountNumber), result.isFraud());
        return result;
    }

    private FraudCheckResult performFraudChecks(
            String accountNumber,
            BigDecimal amount,
            BigDecimal senderBalance
    ) {
        boolean velocityExceeded = isOverVelocity(accountNumber, increaseVelocity(accountNumber));
        boolean amountSuspicious = false;
        if (!velocityExceeded) {
            String average = redisTemplate.opsForValue().get(averageKey(accountNumber));
            redisTemplate.opsForValue().set(averageKey(accountNumber), nextAverage(average, amount));
            amountSuspicious = isOverAverage(average, amount);
        }
        return verdictOf(velocityExceeded, amountSuspicious, senderBalance, amount);
    }

    // ---------------------------------------------------------------- the rules, the same for a transfer and a payout

    /** The first rule that trips gives the reason: velocity, then amount, then balance. */
    private FraudCheckResult verdictOf(boolean velocityExceeded, boolean amountSuspicious, BigDecimal balance, BigDecimal amount) {
        if (velocityExceeded) {
            return new FraudCheckResult(
                    true, "Too many transactions in 60 seconds - Velocity limit exceeded"
            );
        }
        if (amountSuspicious) {
            return new FraudCheckResult(
                    true, "Unusual Transaction amount - exceeded threshold multiplier"
            );
        }
        if (balance.compareTo(BigDecimal.ZERO) > 0
                && isBalanceCheckFailed(balance, amount)) {
            return new FraudCheckResult(
                    true, "Transaction exceed allowed percentage of account balance"
            );
        }
        return new FraudCheckResult(false, null);
    }

    private Long increaseVelocity(String accountNumber) {
        Long count = redisTemplate.opsForValue().increment(velocityKey(accountNumber));
        if (count != null && count == 1) {
            redisTemplate.expire(velocityKey(accountNumber), 60, TimeUnit.SECONDS);
        }
        return count;
    }

    private boolean isOverVelocity(String accountNumber, Long count) {
        log.info("Velocity check - account: {} count: {}/{}", Mask.account(accountNumber), count, maxTransactionPerMinute);
        return count != null && count > maxTransactionPerMinute;
    }

    /** The first amount of an account has no average to compare with, so it is never suspicious. */
    private boolean isOverAverage(String average, BigDecimal amount) {
        if (average == null) {
            return false;
        }
        BigDecimal threshold = new BigDecimal(average).multiply(suspiciousAmountMultiplier);
        log.info("Amount check - suspicious: {}", amount.compareTo(threshold) > 0);
        return amount.compareTo(threshold) > 0;
    }

    private static String nextAverage(String average, BigDecimal amount) {
        return average == null ? amount.toString()
                : new BigDecimal(average).add(amount).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_EVEN).toString();
    }

    private static String velocityKey(String accountNumber) {
        return "fraud-velocity:" + accountNumber;
    }

    private static String averageKey(String accountNumber) {
        return "fraud:average_amount:" + accountNumber;
    }

    private static String verdictKey(String transactionId) {
        return "fraud:verdict:" + transactionId;
    }

    private boolean isBalanceCheckFailed(BigDecimal senderBalance, BigDecimal amount) {
        // Calculate max allowed based on percentage (e.g., senderBalance * 0.90)
        BigDecimal maxAllowed = senderBalance.multiply(maxBalancePercentage);

        log.info("Balance check - suspicious: {}", amount.compareTo(maxAllowed) > 0);   // the limit would show the balance
        return amount.compareTo(maxAllowed) > 0;
    }
}
