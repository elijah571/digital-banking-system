package org.elibanking.transactionservice.service;

import lombok.RequiredArgsConstructor;
import org.elibanking.common.web.RequestIdContext;
import org.elibanking.transactionservice.exception.TransactionAccessDeniedException;
import org.elibanking.transactionservice.exception.TransactionNotFoundException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

/**
 * The transfers that the security check stopped (FLAGGED), and what staff decided about them. Three wrong codes stop a transfer: the
 * money goes back to the sender, and the sender's account is blocked. So a review moves no money. It records if this was fraud or a
 * customer's mistake. Opening the account again is a separate step in account-service, and it needs two people.
 */
@Service
@RequiredArgsConstructor
public class RiskAlerts {

    public enum Outcome {
        FRAUD,
        SAFE
    }

    /** {@code outcome} and the fields after it are null until someone reviews the alert. */
    public record RiskAlertView(String id, String senderAccountNumber, String receiverAccountNumber, String amount, String description,
                                String failureReason, String createdAt, String outcome, String note, String reviewedBy, String reviewedAt) {
    }

    private static final int NOTE_MAX_LENGTH = 200;
    private static final String SELECT = """
            SELECT t.id, t.sender_account_number, t.receiver_account_number, t.amount, t.description, t.failure_reason, t.created_at,
                   r.outcome, r.note, r.reviewed_by, r.reviewed_at
            FROM transactions t LEFT JOIN transaction_risk_review r ON r.transaction_id = t.id
            """;
    private static final RowMapper<RiskAlertView> ROW = (rs, n) -> new RiskAlertView(rs.getString("id"),
            rs.getString("sender_account_number"), rs.getString("receiver_account_number"),
            rs.getBigDecimal("amount").setScale(2).toPlainString(), rs.getString("description"), rs.getString("failure_reason"),
            text(rs.getObject("created_at", LocalDateTime.class)), rs.getString("outcome"), rs.getString("note"),
            rs.getString("reviewed_by"), text(rs.getObject("reviewed_at", LocalDateTime.class)));

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    /** The newest first: the alerts that wait for a review, or the ones that are done. */
    public List<RiskAlertView> list(boolean reviewed, int limit) {
        return jdbc.query(SELECT + " WHERE t.status = 'FLAGGED' AND r.transaction_id IS " + (reviewed ? "NOT NULL" : "NULL")
                + " ORDER BY t.created_at DESC, t.id DESC LIMIT ?", ROW, Math.clamp(limit, 1, 200));
    }

    public RiskAlertView review(String transactionId, Outcome outcome, String note, String staffId) {
        if (note == null || note.isBlank() || note.trim().length() > NOTE_MAX_LENGTH) {
            throw new IllegalArgumentException("note is required, with at most " + NOTE_MAX_LENGTH + " characters");
        }
        record Alert(String status, String senderUserId) {
        }
        Alert alert = jdbc.query("SELECT status, sender_user_id FROM transactions WHERE id = ?",
                        (rs, n) -> new Alert(rs.getString(1), rs.getString(2)), transactionId).stream().findFirst()
                .orElseThrow(() -> new TransactionNotFoundException("Transaction not found: " + transactionId));
        if (staffId.equalsIgnoreCase(alert.senderUserId())) {
            throw new TransactionAccessDeniedException("This is your own transfer, so another member of staff must review it");
        }
        if (!"FLAGGED".equals(alert.status())) {
            throw new IllegalStateException("Only a transfer that the security check stopped can be reviewed");
        }
        try {
            tx.executeWithoutResult(status -> {
                jdbc.update("INSERT INTO transaction_risk_review (transaction_id, outcome, note, reviewed_by, reviewed_at)"
                        + " VALUES (?, ?, ?, ?, UTC_TIMESTAMP(6))", transactionId, outcome.name(), note.trim(), staffId);
                jdbc.update("INSERT INTO transaction_audit_log (actor, action, entity_type, entity_id, correlation_id, details)"
                                + " VALUES (?, 'RISK_ALERT_REVIEWED', 'transaction', ?, ?, JSON_OBJECT('outcome', ?, 'note', ?))",
                        staffId, transactionId, RequestIdContext.current().orElse(null), outcome.name(), note.trim());
            });
        } catch (DuplicateKeyException done) {
            RiskAlertView first = one(transactionId);
            if (!staffId.equals(first.reviewedBy()) || !outcome.name().equals(first.outcome())) {
                throw new IllegalStateException("This alert was already reviewed: " + first.outcome());
            }
        }
        return one(transactionId);
    }

    private RiskAlertView one(String transactionId) {
        return jdbc.queryForObject(SELECT + " WHERE t.id = ?", ROW, transactionId);
    }

    private static String text(LocalDateTime time) {
        return time == null ? null : time.toString();
    }
}
