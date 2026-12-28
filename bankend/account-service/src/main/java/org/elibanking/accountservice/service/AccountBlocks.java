package org.elibanking.accountservice.service;

import org.elibanking.accountservice.audit.AuditLogWriter;
import org.elibanking.accountservice.outbox.AccountActivityEvents;
import org.elibanking.accountservice.outbox.JsonStrings;
import org.elibanking.accountservice.exception.AccountAccessDeniedException;
import org.elibanking.accountservice.exception.AccountNotFoundException;
import org.elibanking.accountservice.exception.AccountStateConflictException;
import org.elibanking.accountservice.security.Caller;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Blocks an account, and opens it again. One person, or the fraud check, may block at once. Opening it again needs two: one member of
 * staff asks, and another one approves. Only the status column is written, because a whole-row save would also write back an old
 * balance while money is moving. Requests are locked before the account, always in that order, so the two cannot deadlock.
 */
@Service
public class AccountBlocks {

    /** The actor of a block that the fraud check made. */
    public static final String FRAUD_CHECK = "fraud-check";

    /** {@code status} is PENDING, APPROVED, REJECTED, or EXPIRED for a request that nobody decided in time. */
    public record UnblockRequestView(long id, String status, String accountNumber, String accountHolderName, String ownerId,
                                     String reason, String requestedBy, String requestedByEmail, String createdAt, String expiresAt,
                                     String decidedBy, String decidedByEmail, String decidedAt, String decisionReason) {
    }

    private record AccountState(String status, String ownerId) {
    }

    private static final int REASON_MAX_LENGTH = 200;
    private static final String SELECT = """
            SELECT r.*, a.account_holder_name, a.owner_id,
                   CASE WHEN r.status = 'PENDING' AND r.expires_at <= UTC_TIMESTAMP(6) THEN 'EXPIRED' ELSE r.status END AS shown_status
            FROM account_unblock_request r LEFT JOIN accounts a ON a.account_number = r.account_number
            """;
    private static final RowMapper<UnblockRequestView> ROW = (rs, n) -> new UnblockRequestView(rs.getLong("id"),
            rs.getString("shown_status"), rs.getString("account_number"), rs.getString("account_holder_name"), rs.getString("owner_id"),
            rs.getString("reason"), rs.getString("requested_by"), rs.getString("requested_by_email"), utc(rs, "created_at"), utc(rs, "expires_at"),
            rs.getString("decided_by"), rs.getString("decided_by_email"), utc(rs, "decided_at"), rs.getString("decision_reason"));

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final AuditLogWriter audit;
    private final AccountActivityEvents activity;
    private final Duration expiresAfter;

    public AccountBlocks(JdbcTemplate jdbc, TransactionTemplate tx, AuditLogWriter audit, AccountActivityEvents activity,
                         @Value("${account.unblock.expires-after:PT24H}") Duration expiresAfter) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.audit = audit;
        this.activity = activity;
        this.expiresAfter = expiresAfter;
    }

    /** Blocking twice changes nothing. A new block also ends a waiting unblock request, because that was asked before this alarm. */
    public void block(String accountNumber, String actor) {
        block(accountNumber, actor, "ACCOUNT_BLOCKED");
    }

    /** The customer stops their own accounts, for example after a stolen phone. Only staff can open them again, with two people. */
    public List<String> freezeOwn(String ownerId) {
        List<String> accounts = jdbc.queryForList("SELECT account_number FROM accounts WHERE owner_id = ? AND account_status <> 'CLOSED'"
                + " ORDER BY account_number", String.class, ownerId);
        if (accounts.isEmpty()) {
            throw new AccountNotFoundException("You have no account to freeze");
        }
        accounts.forEach(account -> block(account, ownerId, "ACCOUNT_FROZEN_BY_CUSTOMER"));
        return accounts;
    }

    private void block(String accountNumber, String actor, String action) {
        tx.executeWithoutResult(status -> {
            AccountState account = lockAccount(accountNumber);
            jdbc.update("UPDATE account_unblock_request SET status = 'REJECTED', decided_by = ?, decided_at = UTC_TIMESTAMP(6),"
                    + " decision_reason = 'The account was blocked again' WHERE waiting_account = ?", actor, accountNumber);
            if (!"ACTIVE".equals(account.status())) {
                return;
            }
            setStatus(accountNumber, "BLOCKED");
            audit.record(actor, action, "ACCOUNT", accountNumber, null, null);
            // The fraud check has its own alert, with the transfer that it stopped (fraud.detected).
            if (!FRAUD_CHECK.equals(actor)) {
                activity.record(actor.equals(account.ownerId()) ? "FROZEN_BY_CUSTOMER" : "BLOCKED", account.ownerId(), accountNumber, null, null);
            }
        });
    }

    /** Asks to open a blocked account again. Nothing changes until another member of staff approves. */
    public UnblockRequestView request(String accountNumber, String reason, Caller staff) {
        String staffId = staff.userId();
        requireReason(reason);
        try {
            return tx.execute(status -> {
                requireBlockedAndNotOwn(accountNumber, staffId);
                // Found first and changed by its id. An UPDATE that finds nothing would lock a gap in the index, and block the INSERT of others.
                jdbc.queryForList("SELECT id FROM account_unblock_request WHERE waiting_account = ? AND expires_at <= UTC_TIMESTAMP(6)",
                        Long.class, accountNumber).forEach(old ->
                        jdbc.update("UPDATE account_unblock_request SET status = 'EXPIRED' WHERE id = ?", old));
                jdbc.update("INSERT INTO account_unblock_request (account_number, reason, requested_by, requested_by_email, created_at, expires_at)"
                                + " VALUES (?, ?, ?, ?, UTC_TIMESTAMP(6), TIMESTAMPADD(SECOND, ?, UTC_TIMESTAMP(6)))",
                        accountNumber, reason.trim(), staffId, staff.email(), expiresAfter.toSeconds());
                UnblockRequestView saved = jdbc.queryForObject(SELECT + " WHERE r.waiting_account = ?", ROW, accountNumber);
                record(staffId, "ACCOUNT_UNBLOCK_REQUESTED", saved, saved.reason());
                return saved;
            });
        } catch (DuplicateKeyException waiting) {
            throw new AccountStateConflictException("A request to unblock this account is already waiting");
        }
    }

    /** The newest first. {@code status} is PENDING, APPROVED, REJECTED or EXPIRED. */
    public List<UnblockRequestView> list(String status, int limit) {
        if (!List.of("PENDING", "APPROVED", "REJECTED", "EXPIRED").contains(status)) {
            throw new IllegalArgumentException("status must be PENDING, APPROVED, REJECTED or EXPIRED");
        }
        return jdbc.query("SELECT * FROM (" + SELECT + ") q WHERE q.shown_status = ? ORDER BY q.id DESC LIMIT ?", ROW, status,
                Math.clamp(limit, 1, 200));
    }

    /** Opens the account. The approver must be another person than the requester, and not the owner of the account. */
    public UnblockRequestView approve(long id, Caller staff) {
        String staffId = staff.userId();
        String accountNumber = accountOf(id);
        return tx.execute(status -> {
            lockAccount(accountNumber);
            UnblockRequestView request = lock(id);
            if (request.status().equals("APPROVED") && staffId.equals(request.decidedBy())) {
                return request;   // the same click again
            }
            requirePending(request);
            if (staffId.equalsIgnoreCase(request.requestedBy())) {
                throw new AccountAccessDeniedException("You asked for this, so another member of staff must approve it");
            }
            requireBlockedAndNotOwn(request.accountNumber(), staffId);
            setStatus(request.accountNumber(), "ACTIVE");
            decide(id, "APPROVED", staff, null);
            record(staffId, "ACCOUNT_UNBLOCKED", request, request.reason());
            activity.record("UNBLOCKED", request.ownerId(), request.accountNumber(), null, null);
            return lock(id);
        });
    }

    /** Refuses a request. The requester may do this too, to take back a mistake. */
    public UnblockRequestView reject(long id, String reason, Caller staff) {
        String staffId = staff.userId();
        requireReason(reason);
        String accountNumber = accountOf(id);
        return tx.execute(status -> {
            lockAccount(accountNumber);
            UnblockRequestView request = lock(id);
            if (request.status().equals("REJECTED") && staffId.equals(request.decidedBy())) {
                return request;
            }
            requirePending(request);
            decide(id, "REJECTED", staff, reason.trim());
            record(staffId, "ACCOUNT_UNBLOCK_REJECTED", request, reason.trim());
            return lock(id);
        });
    }

    private void decide(long id, String status, Caller staff, String reason) {
        jdbc.update("UPDATE account_unblock_request SET status = ?, decided_by = ?, decided_by_email = ?, decided_at = UTC_TIMESTAMP(6),"
                + " decision_reason = ? WHERE id = ?", status, staff.userId(), staff.email(), reason, id);
    }

    private void setStatus(String accountNumber, String status) {
        jdbc.update("UPDATE accounts SET account_status = ?, updated_at = UTC_TIMESTAMP(6) WHERE account_number = ?", status, accountNumber);
    }

    private AccountState lockAccount(String accountNumber) {
        return jdbc.query("SELECT account_status, owner_id FROM accounts WHERE account_number = ? FOR UPDATE",
                        (rs, n) -> new AccountState(rs.getString(1), rs.getString(2)), accountNumber).stream().findFirst()
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + accountNumber));
    }

    private void requireBlockedAndNotOwn(String accountNumber, String staffId) {
        AccountState account = lockAccount(accountNumber);
        if (staffId.equalsIgnoreCase(account.ownerId())) {
            throw new AccountAccessDeniedException("This is your own account, so other members of staff must unblock it");
        }
        if (!"BLOCKED".equals(account.status())) {
            throw new AccountStateConflictException("This account is not blocked");
        }
    }

    /** The account of a request never changes, so it can be read before anything is locked. */
    private String accountOf(long id) {
        return jdbc.queryForList("SELECT account_number FROM account_unblock_request WHERE id = ?", String.class, id).stream().findFirst()
                .orElseThrow(() -> new AccountNotFoundException("Unblock request not found: " + id));
    }

    /** Every change locks the account first and the request second. So two changes to one account wait in line and never deadlock. */
    private UnblockRequestView lock(long id) {
        return jdbc.queryForObject(SELECT + " WHERE r.id = ? FOR UPDATE OF r", ROW, id);
    }

    private void record(String actor, String action, UnblockRequestView request, String reason) {
        audit.record(actor, action, "ACCOUNT", request.accountNumber(), null, "{\"requestId\":" + request.id() + ",\"requestedBy\":"
                + JsonStrings.quote(request.requestedBy()) + ",\"reason\":" + JsonStrings.quote(reason) + "}");
    }

    private static void requirePending(UnblockRequestView request) {
        if (!request.status().equals("PENDING")) {
            throw new AccountStateConflictException("This unblock request is already " + request.status());
        }
    }

    private static void requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("reason is required");
        }
        if (reason.trim().length() > REASON_MAX_LENGTH) {
            throw new IllegalArgumentException("reason may have at most " + REASON_MAX_LENGTH + " characters");
        }
    }

    private static String utc(ResultSet rs, String column) throws SQLException {
        LocalDateTime time = rs.getObject(column, LocalDateTime.class);
        return time == null ? null : time.toInstant(ZoneOffset.UTC).toString();
    }
}
