package org.elibanking.walletservice.idempotency;

import org.elibanking.walletservice.exception.RequestRefusedException;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;

/**
 * Idempotency records for POST /api/v1/wallet/deposits (wallet-plan 3.6), with the flow of transaction-service's:
 * <ol>
 *   <li>{@link #begin}: insert the key as IN_PROGRESS, in its own short transaction, with a lease. If the key exists, a different
 *       request hash is a mismatch (422), a DONE record replays its stored response, a live IN_PROGRESS record is still in progress
 *       (409), and an IN_PROGRESS record whose lease has ended is taken over.</li>
 *   <li>The deposit runs. {@link #recordResource} links the deposit to the key in the transaction that saves it, so a takeover
 *       knows whether a deposit exists and resumes it instead of opening another.</li>
 *   <li>{@link #complete} stores the response and marks the record DONE.</li>
 * </ol>
 * The lease is judged on the database clock. The record is the only store, so a Redis flush cannot repeat a deposit.
 */
@Service
public class IdempotencyService {

    /** A stored response to replay: its status and its JSON body. */
    public record StoredResponse(int status, String body) {
    }

    /**
     * The outcome of {@link #begin}. {@code stored} is set when the request is answered from the record. Otherwise
     * {@code resourceId} is set when an earlier attempt already opened a deposit, and null when none did.
     */
    public record Begin(StoredResponse stored, String resourceId) {
    }

    private record Row(String requestHash, boolean done, Integer responseStatus, String responseBody, String resourceId,
                       boolean live) {
    }

    /** What the server knows about a key when a client asks after a lost answer. */
    public enum Fate { CLOSED, RUNNING, ANSWERED, SAVED }

    /** {@code stored} is set for ANSWERED, and {@code resourceId} for SAVED. */
    public record Settled(Fate fate, StoredResponse stored, String resourceId) {
    }

    /** Takes the place of the request hash in a closed key. A real hash has 64 characters, so no request can match it. */
    private static final String CLOSED = "closed";

    private final JdbcTemplate jdbc;

    public IdempotencyService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Begin begin(String scope, String key, String requestHash, Duration lease) {
        long leaseMicros = lease.toNanos() / 1000;
        try {
            jdbc.update("INSERT INTO wallet_idempotency_record (scope, idem_key, request_hash, status, lease_until)"
                            + " VALUES (?, ?, ?, 'IN_PROGRESS', TIMESTAMPADD(MICROSECOND, ?, CURRENT_TIMESTAMP(6)))",
                    scope, key, requestHash, leaseMicros);
            return new Begin(null, null);
        } catch (DuplicateKeyException existing) {
            Row row = lockRow(scope, key);
            if (CLOSED.equals(row.requestHash())) {
                throw new RequestRefusedException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "This payment was closed before it arrived, and no money moved. Start it again");
            }
            if (!row.requestHash().equals(requestHash)) {
                throw new RequestRefusedException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "Idempotency-Key " + key + " was already used for a different request");
            }
            if (row.done()) {
                return new Begin(new StoredResponse(row.responseStatus(), row.responseBody()), null);
            }
            if (row.live()) {
                throw new RequestRefusedException(HttpStatus.CONFLICT,
                        "A request with Idempotency-Key " + key + " is still in progress; retry after it has finished");
            }
            // The earlier attempt died holding the key. Take it over. If it had opened a deposit, that deposit is resumed.
            jdbc.update("UPDATE wallet_idempotency_record SET lease_until = TIMESTAMPADD(MICROSECOND, ?, CURRENT_TIMESTAMP(6))"
                    + " WHERE scope = ? AND idem_key = ? AND status = 'IN_PROGRESS'", leaseMicros, scope, key);
            return new Begin(null, row.resourceId());
        }
    }

    /** Links the deposit to its key. Must run inside the transaction that saves the deposit, so the two commit together. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordResource(String scope, String key, String resourceId) {
        int updated = jdbc.update("UPDATE wallet_idempotency_record SET resource_id = ?"
                + " WHERE scope = ? AND idem_key = ? AND status = 'IN_PROGRESS' AND resource_id IS NULL", resourceId, scope, key);
        if (updated != 1) {
            throw new IllegalStateException("no IN_PROGRESS idempotency record for Idempotency-Key " + key);
        }
    }

    /** Stores the response and marks the record DONE. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(String scope, String key, int responseStatus, String responseBodyJson) {
        int updated = jdbc.update("UPDATE wallet_idempotency_record SET status = 'DONE', response_status = ?, response_body = ?"
                + " WHERE scope = ? AND idem_key = ? AND status = 'IN_PROGRESS'", responseStatus, responseBodyJson, scope, key);
        if (updated != 1) {
            throw new IllegalStateException("no IN_PROGRESS idempotency record for Idempotency-Key " + key);
        }
    }

    /** Removes an IN_PROGRESS record that opened no deposit, so a retry can start at once. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void release(String scope, String key) {
        jdbc.update("DELETE FROM wallet_idempotency_record WHERE scope = ? AND idem_key = ?"
                + " AND status = 'IN_PROGRESS' AND resource_id IS NULL", scope, key);
    }

    /** Ends the lease now, so a retry takes the key over at once and resumes the deposit this key opened. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void expireLease(String scope, String key) {
        jdbc.update("UPDATE wallet_idempotency_record SET lease_until = CURRENT_TIMESTAMP(6)"
                + " WHERE scope = ? AND idem_key = ? AND status = 'IN_PROGRESS'", scope, key);
    }

    /**
     * Answers "what happened to this key?" for a client that never got its answer. A key that saved nothing is closed for good in the
     * same step. So a client that is told "nothing happened" may pay again, even when its first request is still on the way: that
     * request finds the closed key and is refused.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Settled settle(String scope, String key) {
        try {
            jdbc.update("INSERT INTO wallet_idempotency_record (scope, idem_key, request_hash, status, lease_until)"
                    + " VALUES (?, ?, ?, 'DONE', CURRENT_TIMESTAMP(6))", scope, key, CLOSED);
            return new Settled(Fate.CLOSED, null, null);
        } catch (DuplicateKeyException existing) {
            Row row = lockRow(scope, key);
            if (CLOSED.equals(row.requestHash())) {
                return new Settled(Fate.CLOSED, null, null);
            }
            if (row.done()) {
                return new Settled(Fate.ANSWERED, new StoredResponse(row.responseStatus(), row.responseBody()), null);
            }
            if (row.live()) {
                return new Settled(Fate.RUNNING, null, null);
            }
            if (row.resourceId() != null) {
                return new Settled(Fate.SAVED, null, row.resourceId());
            }
            // The attempt died before it saved anything. If it is only slow, it can no longer link a payment to this key.
            jdbc.update("UPDATE wallet_idempotency_record SET request_hash = ?, status = 'DONE' WHERE scope = ? AND idem_key = ?", CLOSED, scope, key);
            return new Settled(Fate.CLOSED, null, null);
        }
    }

    /** SHA-256 of the canonical request, as lowercase hex (64 characters). */
    public static String hash(String canonicalRequest) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonicalRequest.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /**
     * Many copies of one request at the same moment: each failed INSERT keeps a shared lock on the row, and then two of them wait for each
     * other here. MySQL stops one. Its answer is that the other one is running, and not a server error.
     */
    private Row lockRow(String scope, String key) {
        try {
            return readLocked(scope, key);
        } catch (CannotAcquireLockException another) {
            throw new RequestRefusedException(HttpStatus.CONFLICT, "A request with Idempotency-Key " + key + " is still in progress; retry after it has finished");
        }
    }

    private Row readLocked(String scope, String key) {
        List<Row> rows = jdbc.query("SELECT request_hash, status, response_status, response_body, resource_id,"
                        + " lease_until > CURRENT_TIMESTAMP(6) AS live"
                        + " FROM wallet_idempotency_record WHERE scope = ? AND idem_key = ? FOR UPDATE",
                (rs, n) -> new Row(rs.getString("request_hash"), "DONE".equals(rs.getString("status")),
                        (Integer) rs.getObject("response_status"), rs.getString("response_body"),
                        rs.getString("resource_id"), rs.getBoolean("live")),
                scope, key);
        if (rows.isEmpty()) {
            throw new IllegalStateException("idempotency record vanished for Idempotency-Key " + key);
        }
        return rows.getFirst();
    }
}
