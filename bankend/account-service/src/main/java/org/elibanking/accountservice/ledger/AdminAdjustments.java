package org.elibanking.accountservice.ledger;

import org.elibanking.accountservice.audit.AuditLogWriter;
import org.elibanking.accountservice.outbox.JsonStrings;
import org.elibanking.accountservice.outbox.AccountActivityEvents;
import org.elibanking.common.money.Money;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Admin credit and deduct (wallet-plan 3.4, D5), with two admins (ADM-1). The first admin makes a request, and no money moves. A
 * different admin approves it, and only then it is posted against ADJUSTMENT_EQUITY. So one stolen or dishonest admin login cannot
 * make money. The decision, the posting and the audit row commit together, under a lock on the request, so it is posted once.
 */
@Service
public class AdminAdjustments {

    public enum Direction {
        CREDIT,
        DEDUCT
    }

    /** {@code status} is PENDING, APPROVED, REJECTED, or EXPIRED for a request that nobody decided in time. */
    public record AdjustmentView(long id, String status, Direction direction, String accountNumber, String amount, String currency,
                                 String reason, String requestedBy, String createdAt, String expiresAt, String decidedBy,
                                 String decidedAt, String decisionReason, Long entryId) {
    }

    private record Row(AdjustmentView view, String idempotencyKey) {
    }

    private static final int TEXT_MAX_LENGTH = 200;
    private static final int KEY_MAX_LENGTH = 100;
    /** Expiry uses the database clock, for the check and for the answer. */
    private static final String SELECT = """
            SELECT r.*, CASE WHEN r.status = 'PENDING' AND r.expires_at <= UTC_TIMESTAMP(6) THEN 'EXPIRED' ELSE r.status END AS shown_status
            FROM admin_adjustment_request r
            """;
    private static final RowMapper<Row> ROW = (rs, n) -> new Row(new AdjustmentView(rs.getLong("id"), rs.getString("shown_status"),
            Direction.valueOf(rs.getString("direction")), rs.getString("account_number"),
            LedgerApi.money(rs.getBigDecimal("amount"), rs.getString("currency")), rs.getString("currency"), rs.getString("reason"),
            rs.getString("requested_by"), utc(rs, "created_at"), utc(rs, "expires_at"), rs.getString("decided_by"),
            utc(rs, "decided_at"), rs.getString("decision_reason"), rs.getObject("entry_id", Long.class)), rs.getString("idempotency_key"));

    private final LedgerPostingService ledger;
    private final LedgerReader reader;
    private final AuditLogWriter audit;
    private final AccountActivityEvents activity;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Duration expiresAfter;

    public AdminAdjustments(LedgerPostingService ledger, LedgerReader reader, AuditLogWriter audit,
                            AccountActivityEvents activity, JdbcTemplate jdbc,
                            TransactionTemplate tx, @Value("${admin.adjustments.expires-after:PT24H}") Duration expiresAfter) {
        this.ledger = ledger;
        this.reader = reader;
        this.audit = audit;
        this.activity = activity;
        this.jdbc = jdbc;
        this.tx = tx;
        this.expiresAfter = expiresAfter;
    }

    /** Asks for an adjustment. No money moves. The same key from the same admin gives the same request back. */
    public AdjustmentView request(String accountNumber, Direction direction, String amount, String reason, String idempotencyKey,
                                  String adminId) {
        requireAdmin(adminId);
        requireText("reason", reason, TEXT_MAX_LENGTH);
        requireText("Idempotency-Key", idempotencyKey, KEY_MAX_LENGTH);
        LedgerReader.AccountRow account = account(accountNumber);
        Money money = LedgerReader.parseAmount(amount, account.currency());
        try {
            return tx.execute(status -> {
                jdbc.update("""
                        INSERT INTO admin_adjustment_request (direction, account_number, amount, currency, reason, idempotency_key,
                                                              requested_by, created_at, expires_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, UTC_TIMESTAMP(6), TIMESTAMPADD(SECOND, ?, UTC_TIMESTAMP(6)))
                        """, direction.name(), account.accountNumber(), money.amount(), money.currencyCode(), reason, idempotencyKey,
                        adminId, expiresAfter.toSeconds());
                Row saved = byKey(adminId, idempotencyKey);
                record(adminId, saved, "_REQUESTED", null);
                return saved.view();
            });
        } catch (DuplicateKeyException again) {
            AdjustmentView first = byKey(adminId, idempotencyKey).view();
            boolean same = first.direction() == direction && first.accountNumber().equals(account.accountNumber())
                    && new BigDecimal(first.amount()).compareTo(money.amount()) == 0 && first.reason().equals(reason);
            if (!same) {
                throw new IdempotencyConflictException("this Idempotency-Key was already used for a different adjustment");
            }
            return first;
        }
    }

    /** The newest requests first. {@code status} is PENDING, APPROVED, REJECTED or EXPIRED. */
    public List<AdjustmentView> list(String status, int limit) {
        if (!List.of("PENDING", "APPROVED", "REJECTED", "EXPIRED").contains(status)) {
            throw new InvalidPostingException("status must be PENDING, APPROVED, REJECTED or EXPIRED");
        }
        return jdbc.query("SELECT * FROM (" + SELECT + ") q WHERE q.shown_status = ? ORDER BY q.id DESC LIMIT ?", ROW, status,
                Math.clamp(limit, 1, 200)).stream().map(Row::view).toList();
    }

    /** Moves the money. The approver must be another person than the requester, and not the owner of the account. */
    public AdjustmentView approve(long id, String adminId) {
        requireAdmin(adminId);
        return tx.execute(status -> {
            Row row = lock(id);
            AdjustmentView request = row.view();
            if (request.status().equals("APPROVED") && adminId.equals(request.decidedBy())) {
                return request;   // the same click again
            }
            requirePending(request);
            if (adminId.equalsIgnoreCase(request.requestedBy())) {
                throw new LedgerAccessDeniedException("You asked for this adjustment, so another admin must approve it");
            }
            LedgerReader.AccountRow account = account(request.accountNumber());
            if (adminId.equalsIgnoreCase(account.ownerId())) {
                throw new LedgerAccessDeniedException("This is your own account, so another admin must approve it");
            }
            long entryId = post(row, account, adminId);
            jdbc.update("UPDATE admin_adjustment_request SET status = 'APPROVED', decided_by = ?, decided_at = UTC_TIMESTAMP(6),"
                    + " entry_id = ? WHERE id = ?", adminId, entryId, id);
            record(adminId, row, "", entryId);
            activity.record(request.direction() == Direction.CREDIT ? "CREDITED" : "DEBITED", account.ownerId(), request.accountNumber(),
                    request.amount(), request.reason());
            return lock(id).view();
        });
    }

    /** Refuses a request. The requester may do this too, to take back a mistake. */
    public AdjustmentView reject(long id, String reason, String adminId) {
        requireAdmin(adminId);
        requireText("reason", reason, TEXT_MAX_LENGTH);
        return tx.execute(status -> {
            Row row = lock(id);
            if (row.view().status().equals("REJECTED") && adminId.equals(row.view().decidedBy())) {
                return row.view();
            }
            requirePending(row.view());
            jdbc.update("UPDATE admin_adjustment_request SET status = 'REJECTED', decided_by = ?, decided_at = UTC_TIMESTAMP(6),"
                    + " decision_reason = ? WHERE id = ?", adminId, reason, id);
            record(adminId, row, "_REJECTED", null);
            return lock(id).view();
        });
    }

    private long post(Row row, LedgerReader.AccountRow account, String approver) {
        AdjustmentView request = row.view();
        Money money = LedgerReader.parseAmount(request.amount(), request.currency());
        long adjustmentEquity = reader.systemAccountOf("ADJUSTMENT_EQUITY:" + request.currency())
                .orElseThrow(() -> new LedgerNotFoundException("no ADJUSTMENT_EQUITY account for " + request.currency()));
        List<PostingLine> lines = request.direction() == Direction.CREDIT
                ? List.of(new PostingLine(adjustmentEquity, Side.DEBIT, money),
                        new PostingLine(account.ledgerAccountId(), Side.CREDIT, money))
                : List.of(new PostingLine(account.ledgerAccountId(), Side.DEBIT, money),
                        new PostingLine(adjustmentEquity, Side.CREDIT, money));
        return ledger.post(new PostingRequest("ADMIN_" + request.direction(), "adjustment-" + request.id(), request.reason(),
                row.idempotencyKey(), approver, lines, null)).entryId();
    }

    private void record(String actor, Row row, String suffix, Long entryId) {
        AdjustmentView request = row.view();
        audit.record(actor, "ADMIN_" + request.direction() + suffix, "ACCOUNT", request.accountNumber(), row.idempotencyKey(),
                "{\"requestId\":" + request.id() + ",\"amount\":" + JsonStrings.quote(request.amount()) + ",\"reason\":"
                        + JsonStrings.quote(request.reason()) + ",\"requestedBy\":" + JsonStrings.quote(request.requestedBy())
                        + ",\"entryId\":" + entryId + "}");
    }

    private static String utc(ResultSet rs, String column) throws SQLException {
        LocalDateTime time = rs.getObject(column, LocalDateTime.class);
        return time == null ? null : time.toInstant(ZoneOffset.UTC).toString();
    }

    private Row lock(long id) {
        return jdbc.query(SELECT + " WHERE r.id = ? FOR UPDATE", ROW, id).stream().findFirst()
                .orElseThrow(() -> new LedgerNotFoundException("adjustment request not found: " + id));
    }

    private Row byKey(String adminId, String idempotencyKey) {
        return jdbc.queryForObject(SELECT + " WHERE r.requested_by = ? AND r.idempotency_key = ?", ROW, adminId, idempotencyKey);
    }

    private LedgerReader.AccountRow account(String accountNumber) {
        return reader.accountRow(accountNumber)
                .orElseThrow(() -> new LedgerNotFoundException("no wallet for account " + accountNumber));
    }

    private static void requirePending(AdjustmentView request) {
        if (!request.status().equals("PENDING")) {
            throw new AdjustmentConflictException("this adjustment request is already " + request.status());
        }
    }

    private static void requireAdmin(String adminId) {
        if (adminId == null || adminId.isBlank()) {
            throw new LedgerAccessDeniedException("an admin login is required");
        }
    }

    private static void requireText(String name, String value, int max) {
        if (value == null || value.isBlank()) {
            throw new InvalidPostingException(name + " is required");
        }
        if (value.length() > max) {
            throw new InvalidPostingException(name + " may have at most " + max + " characters");
        }
    }
}
