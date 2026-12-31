package org.elibanking.transactionservice.service;

import org.elibanking.transactionservice.exception.TransactionNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.transactionservice.client.AccountInfo;
import feign.FeignException;
import org.elibanking.transactionservice.client.AccountService;
import org.elibanking.transactionservice.client.LedgerClient;
import org.elibanking.transactionservice.exception.InvalidOtpException;
import org.elibanking.transactionservice.exception.TransactionRejectedException;
import org.elibanking.transactionservice.outbox.OutboxWriter;
import org.elibanking.transactionservice.config.OtpTopicConfig;
import org.elibanking.common.web.Mask;
import org.elibanking.common.web.RequestIdContext;
import org.elibanking.common.events.KafkaEventEnvelope;
import org.elibanking.transactionservice.exception.TransactionAccessDeniedException;
import org.elibanking.transactionservice.security.Caller;
import org.elibanking.transactionservice.dto.TransactionRequest;
import org.elibanking.transactionservice.dto.TransactionResponse;
import org.elibanking.transactionservice.entity.Transaction;
import org.elibanking.transactionservice.entity.TransactionStatus;
import org.elibanking.transactionservice.event.TransactionCompleteEvent;
import org.elibanking.transactionservice.event.TransactionInitiatedEvent;
import org.elibanking.transactionservice.repository.TransactionRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class TransactionalService {

    static final String TRANSACTION_INITIATED_TOPIC = "transaction.initiated";
    private static final String TRANSACTION_COMPLETED_TOPIC = "transaction.completed";
    private static final String TRANSACTION_REFUNDED_TOPIC = "transaction.refunded";
    private static final String TRANSACTION_FAILED_TOPIC = "transaction.failed";
    private static final String FRAUD_DETECTED_TOPIC = "fraud.detected";
    /** Where a transfer's money waits between the hold and the settle or release (wallet-plan 3.4). */
    private static final String IN_FLIGHT = "TRANSFER_IN_FLIGHT:NGN";
    /** A transfer that has not been held after this long is one the request never finished: the recovery job picks it up. */
    private static final java.time.Duration RECOVERY_AGE = java.time.Duration.ofMinutes(2);
    /** Past the code's lifetime, a transfer still waiting for its code is abandoned after this much more (wallet-plan 8.34). */
    private static final java.time.Duration ABANDONED_MARGIN = java.time.Duration.ofMinutes(5);
    /** A claim younger than this belongs to a request that may still be running, so recovery leaves it alone. */
    private static final java.time.Duration CLAIM_SETTLE_TIME = java.time.Duration.ofMinutes(1);

    /** The ledger looked at the hold and refused it: a bad entry, no such account, or not enough money. */
    private static final java.util.Set<Integer> HOLD_REFUSED = java.util.Set.of(400, 404, 422);

    private final TransactionRepository transactionRepository;
    private final AccountService accountService;
    private final LedgerClient ledger;
    private final OutboxWriter transaction_outbox;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final RedisTemplate<String, String> redisTemplate;
    private final OtpCodes otps;
    private final PinGate pins;

    /** A transfer with no idempotency record, for internal callers and tests. The API always goes through IdempotentTransfers. */
    public TransactionResponse transfer(TransactionRequest request, Caller caller) {
        return transfer(request, caller, id -> { });
    }

    /**
     * {@code recordInSameTransaction} gets the new transfer's id inside the transaction that saves it, so the idempotency record
     * and the transfer commit or roll back together (wallet-plan 3.6).
     */
    TransactionResponse transfer(TransactionRequest request, Caller caller, Consumer<String> recordInSameTransaction) {
        log.info("Start Transfer");
        if (request.getSenderAccountNumber().equals(request.getReceiverAccountNumber())) {
            throw new IllegalArgumentException("Sender and receiver accounts must be different");
        }
        if (request.getAmount().stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("Amount must have at most 2 decimal places");
        }
        AccountInfo sender = accountService.getAccount(request.getSenderAccountNumber());
        // Everyone — admins included — can only send money from accounts they own.
        if (!caller.isInternal() && !caller.userId().equals(sender.ownerId())) {
            throw new TransactionAccessDeniedException("You can only transfer from your own accounts");
        }
        // The PIN is checked on every transfer path, once the sender is known to be the caller's own (wallet-plan 8.22).
        pins.check(caller, request.getPin());
        AccountInfo receiver = accountService.getAccount(request.getReceiverAccountNumber());
        requireActive(sender, "sender");
        requireActive(receiver, "receiver");

        Transaction transaction = new Transaction();
        transaction.setSenderAccountNumber(request.getSenderAccountNumber());
        transaction.setSenderUserId(caller.userId());
        transaction.setReceiverAccountNumber(request.getReceiverAccountNumber());
        transaction.setReceiverUserId(receiver.ownerId());
        transaction.setAmount(request.getAmount());
        transaction.setType(request.getType());
        transaction.setStatus(TransactionStatus.PROCESSING);
        transaction.setDescription(request.getDescription());
        transaction.setReferenceNumber(UUID.randomUUID().toString());

        // The row and its initiated event commit together, before any money moves (wallet-plan 3.8). The event is published
        // by the relay only after the hold, so a refused transfer never reaches the fraud check.
        Transaction savedTransaction = tx.execute(status -> {
            Transaction saved = transactionRepository.save(transaction);
            auditStatus(saved, null, TransactionStatus.PROCESSING);
            recordInSameTransaction.accept(saved.getId());
            appendInitiated(saved);
            return saved;
        });
        log.info("Transaction saved: {}", savedTransaction.getId());

        holdFunds(savedTransaction);
        return mapToResponse(savedTransaction);
    }

    /** Asks for the fraud check. It must run inside a transaction. FraudCheckRecovery asks again with the same event. */
    void appendInitiated(Transaction transaction) {
        Map<String, Object> initiated = new HashMap<>();
        initiated.put("transactionId", transaction.getId());
        initiated.put("senderAccountNumber", transaction.getSenderAccountNumber());
        initiated.put("receiverAccountNumber", transaction.getReceiverAccountNumber());
        initiated.put("amount", transaction.getAmount());
        initiated.put("description", transaction.getDescription());
        transaction_outbox.append(TRANSACTION_INITIATED_TOPIC, transaction.getId(), transaction.getId(),
                KafkaEventEnvelope.wrap(TRANSACTION_INITIATED_TOPIC, initiated, RequestIdContext.current().orElse(null)));
    }

    /**
     * Holds a transfer's amount: sender to TRANSFER_IN_FLIGHT (wallet-plan 3.4). A refusal of the hold itself fails the transfer and
     * says why. Any other failure, also a refusal of our login (401, 403) or a limit (429), leaves the row PROCESSING and unheld, and the recovery job holds it later under the same key.
     */
    void holdFunds(Transaction transaction) {
        try {
            ledger.post(entry("TRANSFER_HOLD", transaction, "tx-" + transaction.getId() + "-hold",
                    account(transaction.getSenderAccountNumber(), "DEBIT", transaction.getAmount()),
                    system(IN_FLIGHT, "CREDIT", transaction.getAmount())));
        } catch (FeignException e) {
            if (HOLD_REFUSED.contains(e.status())) {
                transaction.setFailureReason("Hold refused by account-service (" + e.status() + ")");
                fail(transaction);
            }
            throw e;
        }
        transaction.setHeldAt(LocalDateTime.now());
        transactionRepository.save(transaction);
    }

    /**
     * Holds transfers that were committed but never held, for example after a crash between the row and the hold (wallet-plan 3.8).
     * A sender that is no longer active when the job runs fails the transfer instead.
     */
    public void holdStuckTransfers() {
        LocalDateTime cutoff = LocalDateTime.now().minus(RECOVERY_AGE);
        for (Transaction transaction : transactionRepository
                .findTop50ByStatusAndHeldAtIsNullAndCreatedAtBefore(TransactionStatus.PROCESSING, cutoff)) {
            try {
                requireActive(accountService.getAccount(transaction.getSenderAccountNumber()), "sender");
                holdFunds(transaction);
                log.info("Recovered the hold for transaction {}", transaction.getId());
            } catch (TransactionRejectedException e) {
                failUnlessHeld(transaction, e.getMessage());
            } catch (RuntimeException e) {
                log.warn("Recovery of transaction {} failed, will retry: {}", transaction.getId(), Mask.accounts(e.getMessage()));
            }
        }
    }

    /**
     * The sender is not active any more. A crash can come after the ledger took the hold and before we saved that, so the ledger is asked
     * first. A held transfer goes on, and only one that was never held fails. Otherwise its money would stay in flight for good (MONEY-1).
     */
    private void failUnlessHeld(Transaction transaction, String reason) {
        try {
            ledger.entryByKey("tx-" + transaction.getId() + "-hold");
            transaction.setHeldAt(LocalDateTime.now());
            transactionRepository.save(transaction);
            log.warn("Transaction {} was held before its sender became inactive, so it goes on", transaction.getId());
        } catch (FeignException.NotFound neverHeld) {
            transaction.setFailureReason(reason);
            fail(transaction);
        } catch (RuntimeException e) {
            log.warn("Recovery of transaction {} failed, will retry: {}", transaction.getId(), Mask.accounts(e.getMessage()));
        }
    }

    /**
     * A retry of a transfer that an earlier attempt saved (wallet-plan 3.6). It finishes the hold if that never happened, and
     * returns the transfer, so the retry never makes a second one.
     */
    TransactionResponse resume(String transactionId) {
        Transaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException("Transaction not found " + transactionId));
        if (transaction.getStatus() == TransactionStatus.FAILED) {
            throw new TransactionRejectedException(transaction.getFailureReason());
        }
        if (transaction.getStatus() == TransactionStatus.PROCESSING && transaction.getHeldAt() == null) {
            holdFunds(transaction);
        }
        return mapToResponse(transaction);
    }

    public TransactionResponse getTransaction(String transactionId, Caller caller) {
        Transaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException("Transaction not found " + transactionId));
        if (!caller.canAccess(transaction.getSenderUserId())) {
            throw new TransactionAccessDeniedException("You do not have access to transaction " + transactionId);
        }
        return mapToResponse(transaction);
    }

    /** Hard cap on how many transactions one admin list page may return (Issue 15). */
    public static final int MAX_PAGE_SIZE = 200;
    /** Default page size when the admin does not pass {@code limit}. */
    public static final int DEFAULT_PAGE_SIZE = 50;

    /** One page of the admin list: the items plus the opaque cursor for the next page (null on the last page). */
    public record TransactionPage(List<TransactionResponse> items, String nextCursor) {}

    /**
     * Every transaction (ADMIN), kept as a no-arg delegate for existing callers/tests. Bounded: returns at most
     * {@link #DEFAULT_PAGE_SIZE} transactions, newest first. Issue 15: no longer loads the whole table.
     */
    public List<TransactionResponse> getAllTransactions() {
        return getAllTransactions(null, DEFAULT_PAGE_SIZE).items();
    }

    /**
     * Admin list, keyset-paginated like {@code InternalAuditController}: newest first on {@code (createdAt, id)},
     * capped at {@link #MAX_PAGE_SIZE}. {@code cursor} is the opaque token returned as {@code nextCursor} from the
     * previous page; {@code null}/blank starts at the first page.
     */
    public TransactionPage getAllTransactions(String cursor, int limit) {
        int size = Math.max(1, Math.min(limit, MAX_PAGE_SIZE));
        PageRequest page = PageRequest.of(0, size);
        List<Transaction> transactions;
        if (cursor == null || cursor.isBlank()) {
            transactions = transactionRepository.findFirstPage(page);
        } else {
            Cursor c = Cursor.decode(cursor);
            transactions = transactionRepository.findPageAfter(c.createdAt(), c.id(), page);
        }
        String next = transactions.size() < size ? null
                : Cursor.encode(transactions.getLast().getCreatedAt(), transactions.getLast().getId());
        return new TransactionPage(transactions.stream().map(this::mapToResponse).toList(), next);
    }

    /** Opaque keyset cursor over {@code (createdAt, id)}, serialized as base64 of {@code createdAt|id}. */
    private record Cursor(LocalDateTime createdAt, String id) {
        static String encode(LocalDateTime createdAt, String id) {
            String raw = createdAt.toString() + '|' + id;
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String cursor) {
            try {
                String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
                int sep = raw.indexOf('|');
                if (sep < 0) {
                    throw new IllegalArgumentException("missing separator");
                }
                return new Cursor(LocalDateTime.parse(raw.substring(0, sep)), raw.substring(sep + 1));
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Invalid pagination cursor");
            }
        }
    }

    public List<TransactionResponse> getTransactionHistory(String accountNumber, Caller caller) {
        if (!caller.isInternal() && !caller.hasPermission(org.elibanking.common.security.AdminRbac.TRANSACTIONS_READ)) {
            AccountInfo account = accountService.getAccount(accountNumber);
            if (!caller.userId().equals(account.ownerId())) {
                throw new TransactionAccessDeniedException("You do not have access to account " + accountNumber);
            }
        }
        return transactionRepository
                .findHistory(accountNumber)
                .stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    public TransactionResponse verifyOTP(String transactionId, String otp, Caller caller) {
        log.info("OTP verification for transaction: {}", transactionId);

        Transaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException("Transaction not found: " + transactionId));

        // Only the person who started the transfer may confirm it.
        if (!caller.isInternal() && !caller.userId().equals(transaction.getSenderUserId())) {
            throw new TransactionAccessDeniedException("Only the sender can verify this transaction");
        }

        if (transaction.getStatus() != TransactionStatus.PENDING_VERIFICATION) {
            throw new IllegalStateException("Transaction " + transactionId
                    + " is not awaiting OTP verification (status: " + transaction.getStatus() + ")");
        }

        // Each guess takes its place in the count before it is compared (wallet-plan 3c.5 review). Only the first MAX_ATTEMPTS
        // places are compared, so a burst of parallel guesses cannot test more codes than the limit.
        Long attempts = redisTemplate.opsForValue().increment(OtpCodes.attemptsKey(transactionId));
        long count = attempts == null ? OtpCodes.MAX_ATTEMPTS + 1 : attempts;
        if (count == 1) {
            redisTemplate.expire(OtpCodes.attemptsKey(transactionId), OtpCodes.TTL);
        }
        if (count > OtpCodes.MAX_ATTEMPTS) {
            throw alreadyDecided(transactionId);
        }

        String storedHash = redisTemplate.opsForValue().get(OtpCodes.codeKey(transactionId));

        if (storedHash == null) {
            // The code ran out of time, or a request that won earlier already used it. Only one request may act on the expiry.
            if (!claimDecision(transactionId, OtpCodes.Outcome.EXPIRE)) {
                throw alreadyDecided(transactionId);
            }
            log.warn("OTP expired for transaction: {}", transactionId);
            forgetOtp(transactionId);
            if (!releaseExpired(transaction, "OTP expired - transaction cancelled and amount refunded")) throw alreadyDecided(transactionId);
            return responseAfterDecision(transactionId, TransactionStatus.EXPIRED);
        }

        if (otps.matches(transactionId, otp, storedHash)) {
            // The customer may have frozen the account while this transfer waited, for example after a stolen phone. Then the code does not
            // help the thief: the transfer runs out of time, and the money goes back.
            requireActive(accountService.getAccount(transaction.getSenderAccountNumber()), "sender");
            if (!claimDecision(transactionId, OtpCodes.Outcome.COMPLETE)) {
                throw alreadyDecided(transactionId);
            }
            log.info("OTP verified - completing transaction: {}", transactionId);
            forgetOtp(transactionId);
            if (!completeTransaction(transaction, TransactionStatus.PENDING_VERIFICATION)) throw alreadyDecided(transactionId);
            return responseAfterDecision(transactionId, TransactionStatus.COMPLETED);
        }

        // A wrong code counts. The first two only get a 400 and the transfer waits.
        if (count < OtpCodes.MAX_ATTEMPTS) {
            log.warn("Wrong OTP for transaction {} (attempt {} of {})", transactionId, count, OtpCodes.MAX_ATTEMPTS);
            throw new InvalidOtpException(OtpCodes.MAX_ATTEMPTS - count);
        }

        // The third wrong code flags it, refunds it and blocks the account. Only the request that wins the claim does this.
        if (!claimDecision(transactionId, OtpCodes.Outcome.FLAG)) {
            throw alreadyDecided(transactionId);
        }
        log.warn("Wrong OTP for transaction {} for the last time - blocking account and refunding", transactionId);
        forgetOtp(transactionId);
        if (!blockAccountAndCompensate(transaction,
                "Wrong OTP entered - transaction cancelled, account blocked for security")) throw alreadyDecided(transactionId);
        return responseAfterDecision(transactionId, TransactionStatus.FLAGGED);
    }

    private TransactionResponse responseAfterDecision(String id, TransactionStatus expected) {
        Transaction latest = transactionRepository.findById(id).orElseThrow();
        if (latest.getStatus() != expected) throw alreadyDecided(id);
        return mapToResponse(latest);
    }

    /**
     * One decision per code, made by whichever outcome gets here first: a correct code, the third wrong one, or expiry.
     * The request that wins acts on it. Every other request is refused, so a code settles or blocks at most once.
     * The claim records its outcome and its time, so recovery can finish it after a crash (wallet-plan 8.34).
     */
    private boolean claimDecision(String transactionId, OtpCodes.Outcome outcome) {
        return Boolean.TRUE.equals(redisTemplate.opsForValue()
                .setIfAbsent(OtpCodes.decisionKey(transactionId),
                        OtpCodes.encodeDecision(outcome, Instant.now()), OtpCodes.DECISION_TTL));
    }

    private OtpCodes.Decision decisionOf(String transactionId) {
        String stored = redisTemplate.opsForValue().get(OtpCodes.decisionKey(transactionId));
        return stored == null ? null : OtpCodes.decodeDecision(stored);
    }

    /**
     * Ends the transfers that were left waiting for their code (wallet-plan 8.34). Nothing else moves a PENDING_VERIFICATION
     * transfer on, so without this its hold would stay forever. A transfer is a candidate once it is older than the code's
     * lifetime plus a margin. It is acted on only when its code is gone, and what it does depends on the recorded decision:
     * a claim that got past the point of no return is finished, never released.
     */
    public void expireAbandonedVerifications() {
        LocalDateTime cutoff = LocalDateTime.now().minus(OtpCodes.TTL).minus(ABANDONED_MARGIN);
        for (Transaction transaction : transactionRepository
                .findExpiredVerifications(cutoff)) {
            try {
                resolveAbandoned(transaction.getId());
            } catch (RuntimeException e) {
                log.warn("Recovery of abandoned transfer {} failed, will retry: {}", transaction.getId(), Mask.accounts(e.getMessage()));
            }
        }
    }

    private void resolveAbandoned(String transactionId) {
        Transaction transaction = transactionRepository.findById(transactionId).orElse(null);
        if (transaction == null || transaction.getStatus() != TransactionStatus.PENDING_VERIFICATION) {
            return;
        }

        OtpCodes.Decision decision = decisionOf(transactionId);
        OtpCodes.Outcome outcome;
        if (decision != null) {
            // A claim still being acted on by a live request is left alone. An older one was left by a crash, so it is finished.
            if (decision.at().isAfter(Instant.now().minus(CLAIM_SETTLE_TIME))) {
                return;
            }
            outcome = decision.outcome();
        } else {
            if (Boolean.TRUE.equals(redisTemplate.hasKey(OtpCodes.codeKey(transactionId)))) {
                return; // the code is still valid, so the user may still enter it
            }
            // Nothing decided and no code left: the same claim a late verify would make. If another request wins it, that one acts.
            if (!claimDecision(transactionId, OtpCodes.Outcome.EXPIRE)) {
                return;
            }
            outcome = OtpCodes.Outcome.EXPIRE;
        }

        log.warn("Abandoned transfer {}: finishing the recorded outcome {}", transactionId, outcome);
        switch (outcome) {
            case COMPLETE -> {
                forgetOtp(transactionId);
                completeTransaction(transaction, TransactionStatus.PENDING_VERIFICATION);
            }
            case FLAG -> {
                forgetOtp(transactionId);
                blockAccountAndCompensate(transaction,
                        "Wrong OTP entered - transaction cancelled, account blocked for security");
            }
            case EXPIRE -> {
                forgetOtp(transactionId);
                releaseExpired(transaction, "OTP expired - transaction cancelled and amount refunded");
            }
        }
    }

    private static IllegalStateException alreadyDecided(String transactionId) {
        return new IllegalStateException("Transaction " + transactionId
                + " is not awaiting OTP verification (it was already decided)");
    }

    /** Removes the code and its attempt count. A code is single use, whatever the outcome. */
    private void forgetOtp(String transactionId) {
        redisTemplate.delete(OtpCodes.codeKey(transactionId));
        redisTemplate.delete(OtpCodes.attemptsKey(transactionId));
    }

    private boolean compensateTransaction(Transaction transaction, String reason) {
        return refund(transaction, reason, TransactionStatus.FLAGGED);
    }

    /** An expired code: the same release as a flagged transfer, but the transfer ends as EXPIRED (wallet-plan 8.34). */
    private boolean releaseExpired(Transaction transaction, String reason) {
        return refund(transaction, reason, TransactionStatus.EXPIRED);
    }

    private boolean refund(Transaction transaction, String reason, TransactionStatus endState) {
        if (!claimRefund(transaction.getId(), endState, reason)) return false;
        finishClaim(transaction.getId());
        return true;
    }

    private boolean blockAccountAndCompensate(Transaction transaction, String reason) {
        log.warn("fraud.detected will be published from the transaction transaction_outbox - account: {} blocked",
                Mask.account(transaction.getSenderAccountNumber()));

        return compensateTransaction(transaction, reason);
    }

    private boolean completeTransaction(Transaction transaction, TransactionStatus expected) {
        if (!claimSettlement(transaction.getId(), expected)) return false;
        finishClaim(transaction.getId());
        return true;
    }

    private boolean claimSettlement(String id, TransactionStatus expected) {
        LocalDateTime claimedAt = LocalDateTime.now();
        return tx.execute(status -> {
            int changed = jdbc.update("UPDATE transactions SET status='SETTLING', final_status='COMPLETED', final_reason=NULL, final_claimed_at=?, version=version+1 WHERE id=? AND status=? AND held_at IS NOT NULL", claimedAt, id, expected.name());
            if (changed == 1) auditStatus(transactionRepository.findById(id).orElseThrow(), expected, TransactionStatus.SETTLING);
            return changed == 1;
        });
    }

    private boolean claimRefund(String id, TransactionStatus finalStatus, String reason) {
        LocalDateTime claimedAt = LocalDateTime.now();
        return Boolean.TRUE.equals(tx.execute(status -> {
            int changed = jdbc.update("UPDATE transactions SET status='REFUNDING', final_status=?, final_reason=?, final_claimed_at=?, version=version+1 WHERE id=? AND status='PENDING_VERIFICATION' AND held_at IS NOT NULL", finalStatus.name(), reason, claimedAt, id);
            if (changed == 1) auditStatus(transactionRepository.findById(id).orElseThrow(), TransactionStatus.PENDING_VERIFICATION, TransactionStatus.REFUNDING);
            return changed == 1;
        }));
    }

    public void recoverFinalizationClaims() {
        LocalDateTime cutoff = LocalDateTime.now().minus(CLAIM_SETTLE_TIME);
        for (Transaction transaction : transactionRepository.findTop50ByStatusInAndFinalClaimedAtBefore(
                List.of(TransactionStatus.SETTLING, TransactionStatus.REFUNDING), cutoff)) {
            try {
                finishClaim(transaction.getId());
            } catch (RuntimeException e) {
                log.error("Finalization recovery failed for transaction {}: {}", transaction.getId(), Mask.accounts(e.toString()));
            }
        }
    }

    private void finishClaim(String id) {
        Transaction transaction = transactionRepository.findById(id).orElse(null);
        if (transaction == null) return;
        if (transaction.getStatus() == TransactionStatus.SETTLING) {
            postSettlement(transaction);
            transaction.setCompletedAt(LocalDateTime.now());
            Transaction claimed = transaction;
            finalizeClaim(claimed, TransactionStatus.SETTLING, TransactionStatus.COMPLETED, () -> transaction_outbox.append(
                    TRANSACTION_COMPLETED_TOPIC, id, id,
                    KafkaEventEnvelope.wrap(TRANSACTION_COMPLETED_TOPIC, eventPayload(claimed), RequestIdContext.current().orElse(null))));
        } else if (transaction.getStatus() == TransactionStatus.REFUNDING) {
            TransactionStatus end = transaction.getFinalStatus();
            if (end != TransactionStatus.FLAGGED && end != TransactionStatus.EXPIRED) {
                throw new IllegalStateException("REFUNDING transaction has invalid final status: " + id);
            }
            String reason = transaction.getFinalReason();
            postRefund(transaction);
            transaction.setFailureReason(reason + " | Refunded at " + LocalDateTime.now());
            Transaction claimed = transaction;
            finalizeClaim(claimed, TransactionStatus.REFUNDING, end, () -> appendRefundEvents(claimed, reason, end));
        }
    }

    private void postSettlement(Transaction transaction) {
        ledger.post(entry("TRANSFER_SETTLE", transaction, "tx-" + transaction.getId() + "-final",
                system(IN_FLIGHT, "DEBIT", transaction.getAmount()),
                account(transaction.getReceiverAccountNumber(), "CREDIT", transaction.getAmount())));
    }

    private void postRefund(Transaction transaction) {
        ledger.post(entry("TRANSFER_RELEASE", transaction, "tx-" + transaction.getId() + "-final",
                system(IN_FLIGHT, "DEBIT", transaction.getAmount()),
                account(transaction.getSenderAccountNumber(), "CREDIT", transaction.getAmount())));
    }

    private Map<String, Object> eventPayload(Transaction transaction) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("transactionId", transaction.getId());
        payload.put("userId", transaction.getSenderUserId());
        payload.put("senderAccountNumber", transaction.getSenderAccountNumber());
        payload.put("receiverAccountNumber", transaction.getReceiverAccountNumber());
        payload.put("receiverUserId", transaction.getReceiverUserId());
        payload.put("amount", transaction.getAmount());
        payload.put("description", transaction.getDescription());
        return payload;
    }

    private void appendRefundEvents(Transaction transaction, String reason, TransactionStatus end) {
        Map<String, Object> refundEvent = new HashMap<>();
        refundEvent.put("transactionId", transaction.getId());
        refundEvent.put("userId", transaction.getSenderUserId());
        refundEvent.put("senderAccountNumber", transaction.getSenderAccountNumber());
        refundEvent.put("amount", transaction.getAmount());
        refundEvent.put("reason", reason);
        transaction_outbox.append(TRANSACTION_REFUNDED_TOPIC, transaction.getId(), transaction.getId(),
                KafkaEventEnvelope.wrap(TRANSACTION_REFUNDED_TOPIC, refundEvent, RequestIdContext.current().orElse(null)));
        if (end == TransactionStatus.FLAGGED) {
            Map<String, Object> fraud = new HashMap<>();
            fraud.put("transactionId", transaction.getId());
            fraud.put("userId", transaction.getSenderUserId());
            fraud.put("accountNumber", transaction.getSenderAccountNumber());
            fraud.put("amount", transaction.getAmount());
            fraud.put("reason", reason);
            transaction_outbox.append(FRAUD_DETECTED_TOPIC, transaction.getId(), transaction.getId(),
                    KafkaEventEnvelope.wrap(FRAUD_DETECTED_TOPIC, fraud, RequestIdContext.current().orElse(null)));
        }
    }

    private void finalizeClaim(Transaction transaction, TransactionStatus claimed, TransactionStatus end, Runnable appendEvents) {
        tx.executeWithoutResult(status -> {
        int changed = jdbc.update("UPDATE transactions SET status=?, completed_at=?, failure_reason=?, version=version+1 WHERE id=? AND status=?", end.name(), transaction.getCompletedAt(), transaction.getFailureReason(), transaction.getId(), claimed.name());
            if (changed == 1) {
                transaction.setStatus(end);
                auditStatus(transaction, claimed, end);
                appendEvents.run();
            }
        });
    }

    public void processCleanResult(String transactionId) {
        log.info("Processing clean fraud result for transaction: {}", transactionId);

        Transaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException("Transaction not found: " + transactionId));

        if (transaction.getStatus() != TransactionStatus.PROCESSING) {
            log.warn("Transaction {} not PROCESSING - skipping", transactionId);
            return;
        }
        if (transaction.getHeldAt() == null) {
            throw new IllegalStateException("Clean result arrived before transfer hold: " + transactionId);
        }

        // Fixed: Clean fraud check should complete or progress the transaction, not refund it
        completeTransaction(transaction, TransactionStatus.PROCESSING);
    }

    /**
     * Moves the transfer to PENDING_VERIFICATION and sends its code, all or nothing. If the code cannot be stored, for example because
     * Redis is down, the move rolls back, and the retry of the event starts again. Returns false when another result was first.
     */
    public boolean startVerification(String transactionId, Supplier<Map<String, Object>> newCodeEvent) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            if (!claimPendingVerification(transactionId)) {
                return false;
            }
            transaction_outbox.append(OtpTopicConfig.NOTIFICATION_OTP_TOPIC, transactionId, transactionId,
                    KafkaEventEnvelope.wrap(OtpTopicConfig.NOTIFICATION_OTP_TOPIC, newCodeEvent.get(),
                            RequestIdContext.current().orElse(null)));
            return true;
        }));
    }

    public boolean claimPendingVerification(String transactionId) {
        LocalDateTime startedAt = LocalDateTime.now();
        return Boolean.TRUE.equals(tx.execute(status -> {
            int claimed = jdbc.update("UPDATE transactions SET status='PENDING_VERIFICATION', verification_started_at=?, version=version+1 WHERE id=? AND status='PROCESSING' AND held_at IS NOT NULL", startedAt, transactionId);
            if (claimed == 1) auditStatus(transactionRepository.findById(transactionId).orElseThrow(), TransactionStatus.PROCESSING, TransactionStatus.PENDING_VERIFICATION);
            return claimed == 1;
        }));
    }

    /** The transfer ends before any money moved. */
    private void fail(Transaction transaction) {
        updateStatus(transaction, TransactionStatus.FAILED, () -> transaction_outbox.append(TRANSACTION_FAILED_TOPIC, transaction.getId(),
                transaction.getId(), KafkaEventEnvelope.wrap(TRANSACTION_FAILED_TOPIC, eventPayload(transaction),
                        RequestIdContext.current().orElse(null))));
    }

    private void updateStatus(Transaction transaction, TransactionStatus next, Runnable appendEvents) {
        TransactionStatus previous = transaction.getStatus();
        if (previous == next) return;
        tx.executeWithoutResult(status -> {
            transaction.setStatus(next);
            transactionRepository.save(transaction);
            auditStatus(transaction, previous, next);
            appendEvents.run();
        });
    }

    private void auditStatus(Transaction transaction, TransactionStatus previous, TransactionStatus next) {
        jdbc.update("INSERT INTO transaction_audit_log (actor, action, entity_type, entity_id, correlation_id, details) " +
                        "VALUES (?, 'TRANSACTION_STATUS_CHANGED', 'transaction', ?, ?, JSON_OBJECT('from', ?, 'to', ?))",
                transaction.getSenderUserId() == null ? "transaction-service" : transaction.getSenderUserId(),
                transaction.getId(), RequestIdContext.current().orElse(null),
                previous == null ? null : previous.name(), next.name());
    }

    private void requireActive(AccountInfo account, String role) {
        if (!"ACTIVE".equals(account.status())) {
            throw new TransactionRejectedException("The " + role + " account is not active");
        }
    }

    private static LedgerClient.LedgerEntryRequest entry(String type, Transaction transaction, String key,
                                                         LedgerClient.LedgerLine... lines) {
        return new LedgerClient.LedgerEntryRequest(type, key, transaction.getReferenceNumber(),
                transaction.getId(), "transaction-service", List.of(lines));
    }

    private static LedgerClient.LedgerLine account(String accountNumber, String side, BigDecimal amount) {
        return new LedgerClient.LedgerLine(accountNumber, null, side, money(amount), "NGN");
    }

    private static LedgerClient.LedgerLine system(String code, String side, BigDecimal amount) {
        return new LedgerClient.LedgerLine(null, code, side, money(amount), "NGN");
    }

    private static String money(BigDecimal amount) {
        return amount.setScale(2).toPlainString();
    }

    public TransactionResponse mapToResponse(Transaction transaction) {
        TransactionResponse response = new TransactionResponse();
        response.setId(transaction.getId());
        response.setSenderAccountNumber(transaction.getSenderAccountNumber());
        response.setReceiverAccountNumber(transaction.getReceiverAccountNumber());
        response.setAmount(transaction.getAmount());
        response.setType(transaction.getType());
        response.setStatus(transaction.getStatus() == TransactionStatus.SETTLING
                || transaction.getStatus() == TransactionStatus.REFUNDING
                ? TransactionStatus.PROCESSING : transaction.getStatus());
        response.setDescription(transaction.getDescription());
        response.setReferenceNumber(transaction.getReferenceNumber());
        response.setFailureReason(transaction.getFailureReason());
        response.setCreatedAt(transaction.getCreatedAt());
        response.setCompletedAt(transaction.getCompletedAt());
        return response;
    }
}
