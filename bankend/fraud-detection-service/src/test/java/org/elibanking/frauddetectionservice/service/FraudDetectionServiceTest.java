package org.elibanking.frauddetectionservice.service;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.elibanking.frauddetectionservice.client.AccountServiceClient;
import org.elibanking.frauddetectionservice.model.FraudCheckResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.concurrent.CompletableFuture;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Fast unit tests of the three fraud rules and their side effects. Redis, Kafka and the account client are mocked, so no Docker is needed.
 *
 * Rules under test (see {@link FraudDetectionService}):
 *  - velocity: fraud when the per-account counter {@code count > max-transactions-per-minute}
 *  - amount:   fraud when {@code amount > storedAverage * suspicious-amount-multiplier} (first seen amount is never suspicious)
 *  - balance:  fraud when {@code amount > balance * max-balance-percentage} (skipped when balance <= 0)
 * Rules run in that order; the first that trips wins.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FraudDetectionServiceTest {

    private static final int MAX_TX_PER_MINUTE = 5;
    private static final BigDecimal MULTIPLIER = new BigDecimal("5");
    private static final BigDecimal MAX_BALANCE_PCT = new BigDecimal("0.90");

    private static final String ACCOUNT = "1234567890";
    private static final String VELOCITY_KEY = "fraud-velocity:" + ACCOUNT;
    private static final String AVERAGE_KEY = "fraud:average_amount:" + ACCOUNT;
    private static final String VERIFICATION_TOPIC = "transaction.verification.required";
    private static final String CLEAN_TOPIC = "fraud.check.clean";

    @Mock
    AccountServiceClient accountServiceClient;
    @Mock
    KafkaTemplate<String, Object> kafkaTemplate;
    @Mock
    RedisTemplate<String, String> redisTemplate;
    @Mock
    ValueOperations<String, String> valueOps;

    FraudDetectionService service;

    @BeforeEach
    void setUp() {
        service = new FraudDetectionService(accountServiceClient, kafkaTemplate, redisTemplate);
        ReflectionTestUtils.setField(service, "maxTransactionPerMinute", MAX_TX_PER_MINUTE);
        ReflectionTestUtils.setField(service, "suspiciousAmountMultiplier", MULTIPLIER);
        ReflectionTestUtils.setField(service, "maxBalancePercentage", MAX_BALANCE_PCT);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(java.time.Duration.class))).thenReturn(true);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));
    }

    // ---- helpers -----------------------------------------------------------

    /** The velocity counter returns {@code count}; the average key already holds {@code average} so the amount rule is exercised. */
    private void redisState(long velocityCount, String average) {
        when(valueOps.increment(VELOCITY_KEY)).thenReturn(velocityCount);
        when(valueOps.get(AVERAGE_KEY)).thenReturn(average);
    }

    /** @param balance the money before the withdrawal. The amount is held first, so the account service answers with what is left. */
    private FraudCheckResult check(String amount, String balance) {
        when(accountServiceClient.getBalance(ACCOUNT)).thenReturn(new BigDecimal(balance).subtract(new BigDecimal(amount)));
        return service.checkWithdrawal(ACCOUNT, new BigDecimal(amount));
    }

    // ---- velocity rule -----------------------------------------------------

    @Test
    void velocityAtTheLimitIsClean() {
        // count == max (5) is NOT > max, so still allowed
        redisState(MAX_TX_PER_MINUTE, "100");
        FraudCheckResult result = check("10", "100000");
        assertThat(result.isFraud()).isFalse();
        assertThat(result.getReason()).isNull();
    }

    @Test
    void velocityJustOverTheLimitIsFraud() {
        // count == max + 1 (6) is > max -> velocity breach
        redisState(MAX_TX_PER_MINUTE + 1, "100");
        FraudCheckResult result = check("10", "100000");
        assertThat(result.isFraud()).isTrue();
        assertThat(result.getReason()).contains("Velocity limit exceeded");
    }

    @Test
    void firstTransactionInWindowSetsTheExpiry() {
        when(valueOps.increment(VELOCITY_KEY)).thenReturn(1L);
        when(valueOps.get(AVERAGE_KEY)).thenReturn("100");
        check("10", "100000");
        // only the first call in a window arms the 60s TTL
        verify(redisTemplate).expire(eq(VELOCITY_KEY), eq(60L), any());
    }

    @Test
    void laterTransactionInWindowDoesNotResetExpiry() {
        redisState(3, "100");
        check("10", "100000");
        verify(redisTemplate, never()).expire(anyString(), anyLong(), any());
    }

    // ---- amount rule -------------------------------------------------------

    @Test
    void firstEverAmountIsNeverSuspiciousAndSeedsTheAverage() {
        when(valueOps.increment(VELOCITY_KEY)).thenReturn(1L);
        when(valueOps.get(AVERAGE_KEY)).thenReturn(null); // no history yet
        FraudCheckResult result = check("999999", "100000000");
        assertThat(result.isFraud()).isFalse();
        // the unseen amount is stored verbatim as the first average
        verify(valueOps).set(AVERAGE_KEY, "999999");
    }

    @Test
    void amountAtThresholdIsClean() {
        // average 100, multiplier 5 -> threshold 500; amount == 500 is NOT > 500
        redisState(1, "100");
        FraudCheckResult result = check("500", "100000000");
        assertThat(result.isFraud()).isFalse();
    }

    @Test
    void amountJustOverThresholdIsFraud() {
        // threshold 500; 500.01 > 500 -> suspicious amount
        redisState(1, "100");
        FraudCheckResult result = check("500.01", "100000000");
        assertThat(result.isFraud()).isTrue();
        assertThat(result.getReason()).contains("Unusual Transaction amount");
    }

    @Test
    void amountRuleRecomputesTheRunningAverage() {
        // average 100, amount 300 (<= threshold 500 so clean); new average = (100+300)/2 = 200.00
        redisState(1, "100");
        check("300", "100000000");
        verify(valueOps).set(AVERAGE_KEY, "200.00");
    }

    // ---- balance rule ------------------------------------------------------

    @Test
    void amountAtBalancePercentageIsClean() {
        // balance 1000 * 0.90 = 900 allowed; amount == 900 is NOT > 900
        redisState(1, "100000"); // large average so the amount rule never trips here
        FraudCheckResult result = check("900", "1000");
        assertThat(result.isFraud()).isFalse();
    }

    @Test
    void amountJustOverBalancePercentageIsFraud() {
        // allowed 900; 900.01 > 900 -> balance breach
        redisState(1, "100000");
        FraudCheckResult result = check("900.01", "1000");
        assertThat(result.isFraud()).isTrue();
        assertThat(result.getReason()).contains("exceed allowed percentage of account balance");
    }

    @Test
    void balanceRuleIsSkippedWhenBalanceIsZero() {
        // balance <= 0 disables the balance rule entirely, so even a huge amount passes it
        redisState(1, "100000");
        FraudCheckResult result = check("500000", "0");
        assertThat(result.isFraud()).isFalse();
    }

    /** A thief takes everything. What is left is zero, and that must not switch the rule off. */
    @Test
    void aWithdrawalThatEmptiesTheAccountIsFraud() {
        redisState(1, "100000");
        assertThat(check("1000", "1000").isFraud()).isTrue();
    }

    // ---- rule ordering -----------------------------------------------------

    @Test
    void velocityWinsOverAmountAndBalanceWhenAllWouldTrip() {
        // velocity breach (6 > 5); amount and balance would also fail, but velocity is checked first
        redisState(MAX_TX_PER_MINUTE + 1, "1");
        FraudCheckResult result = check("1000000", "100");
        assertThat(result.getReason()).contains("Velocity limit exceeded");
    }

    @Test
    void amountWinsOverBalanceWhenBothWouldTrip() {
        // within velocity; amount 2000 > threshold 500 AND > balance*0.9 (900), but amount is checked before balance
        redisState(1, "100");
        FraudCheckResult result = check("2000", "1000");
        assertThat(result.getReason()).contains("Unusual Transaction amount");
    }

    // ---- false-positive guard ---------------------------------------------

    @Test
    void anOrdinaryTransactionIsNotFlagged() {
        // low velocity, amount well under both the average multiplier and the balance cap
        redisState(2, "1000");
        FraudCheckResult result = check("100", "1000000");
        assertThat(result.isFraud()).isFalse();
        assertThat(result.getReason()).isNull();
    }

    // ---- side effect: the event path on checkTransaction -------------------

    @Test
    void cleanTransactionPublishesAFraudCheckCleanEvent() {
        redisState(1, "1000");
        Map<String, Object> payload = txPayload("tx-clean-1", ACCOUNT, "100");
        when(accountServiceClient.getBalance(ACCOUNT)).thenReturn(new BigDecimal("1000000"));

        service.checkTransaction(payload);

        ProducerRecord<String, Object> record = captureSentRecord();
        assertThat(record.topic()).isEqualTo(CLEAN_TOPIC);
        assertThat(record.key()).isEqualTo("tx-clean-1");
        Map<String, Object> body = envelopeBody(record);
        assertThat(body.get("isFraud")).isEqualTo(false);
        assertThat(body.get("transactionId")).isEqualTo("tx-clean-1");
    }

    @Test
    void failedKafkaConfirmationFailsTheFraudHandler() {
        redisState(1, "1000");
        when(accountServiceClient.getBalance(ACCOUNT)).thenReturn(new BigDecimal("1000000"));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(
                CompletableFuture.failedFuture(new IllegalStateException("broker unavailable")));
        assertThatThrownBy(() -> service.checkTransaction(txPayload("tx-fail", ACCOUNT, "100")))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void detectedFraudPublishesTheVerificationRequiredEventWithTheReason() {
        // velocity breach -> fraud; the service asks for OTP verification instead of letting it through
        redisState(MAX_TX_PER_MINUTE + 1, "1000");
        Map<String, Object> payload = txPayload("tx-fraud-1", ACCOUNT, "100");
        when(accountServiceClient.getBalance(ACCOUNT)).thenReturn(new BigDecimal("1000000"));

        service.checkTransaction(payload);

        ProducerRecord<String, Object> record = captureSentRecord();
        assertThat(record.topic()).isEqualTo(VERIFICATION_TOPIC);
        assertThat(record.key()).isEqualTo("tx-fraud-1");
        Map<String, Object> body = envelopeBody(record);
        assertThat(body.get("transactionId")).isEqualTo("tx-fraud-1");
        assertThat(body.get("accountNumber")).isEqualTo(ACCOUNT);
        assertThat(body.get("reason").toString()).contains("Velocity limit exceeded");
    }

    @Test
    void checkTransactionReadsTheSenderBalanceFromTheAccountService() {
        redisState(1, "1000");
        Map<String, Object> payload = txPayload("tx-clean-2", ACCOUNT, "100");
        when(accountServiceClient.getBalance(ACCOUNT)).thenReturn(new BigDecimal("1000000"));

        service.checkTransaction(payload);

        verify(accountServiceClient).getBalance(ACCOUNT);
    }

    /** The amount is held before the check, so the balance that the check reads is what is left. */
    @ParameterizedTest
    @CsvSource({
            "5000, 5200, false",   // about half of 10,200
            "900,  100,  false",   // exactly 90%
            "901,  99,   true",
            "1000, 0,    true"})   // all of the money
    void theBalanceRuleLooksAtTheBalanceBeforeTheTransfer(String amount, String leftAfterTheHold, boolean suspicious) {
        redisState(1, null);
        when(accountServiceClient.getBalance(ACCOUNT)).thenReturn(new BigDecimal(leftAfterTheHold));

        service.checkTransaction(txPayload("tx-balance", ACCOUNT, amount));

        assertThat(captureSentRecord().topic().equals(VERIFICATION_TOPIC)).isEqualTo(suspicious);
    }

    // ---- helpers for the event path ---------------------------------------

    private static Map<String, Object> txPayload(String txId, String account, String amount) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("transactionId", txId);
        payload.put("senderAccountNumber", account);
        payload.put("amount", amount);
        return payload;
    }

    @SuppressWarnings("unchecked")
    private ProducerRecord<String, Object> captureSentRecord() {
        ArgumentCaptor<ProducerRecord<String, Object>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(captor.capture());
        return captor.getValue();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> envelopeBody(ProducerRecord<String, Object> record) {
        Map<String, Object> envelope = (Map<String, Object>) record.value();
        return (Map<String, Object>) envelope.get("payload");
    }
}
