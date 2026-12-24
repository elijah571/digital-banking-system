package org.elibanking.authservice.service;

import lombok.RequiredArgsConstructor;
import org.elibanking.authservice.config.AuthProperties;
import org.elibanking.authservice.dto.AccessRequestView;
import org.elibanking.authservice.entity.Role;
import org.elibanking.authservice.entity.User;
import org.elibanking.authservice.exception.AuthException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** The table of access requests. {@link UserAdminService} has the rules. Expiry uses the database clock. */
@Repository
@RequiredArgsConstructor
class StaffAccessRequests {

    private static final String SELECT = """
            SELECT r.*, u.email, CASE WHEN r.status = 'PENDING' AND r.expires_at <= UTC_TIMESTAMP(6) THEN 'EXPIRED' ELSE r.status END AS shown_status
            FROM staff_access_request r JOIN users u ON u.id = r.user_id
            """;
    private static final RowMapper<AccessRequestView> ROW = (rs, n) -> new AccessRequestView(rs.getLong("id"), rs.getString("shown_status"),
            rs.getString("user_id"), rs.getString("email"), Role.valueOf(rs.getString("previous_role")), rs.getBoolean("previous_enabled"),
            Role.valueOf(rs.getString("requested_role")), rs.getBoolean("requested_enabled"), rs.getString("requested_by"),
            utc(rs, "created_at"), utc(rs, "expires_at"), rs.getString("decided_by"), utc(rs, "decided_at"));

    private final JdbcTemplate jdbc;
    private final AuthProperties props;

    /** The open request for the same change by the same admin. The caller holds the lock on the user row. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<AccessRequestView> findSame(User user, Role role, boolean enabled, String adminId) {
        return jdbc.query("SELECT * FROM (" + SELECT + """
                ) q WHERE q.user_id = ? AND q.shown_status = 'PENDING' AND q.requested_by = ? AND q.requested_role = ?
                AND q.requested_enabled = ? AND q.previous_role = ? AND q.previous_enabled = ? LIMIT 1
                """, ROW, user.getId(), adminId, role.name(), enabled, user.getRole().name(), user.isEnabled()).stream().findFirst();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AccessRequestView create(User user, Role role, boolean enabled, String adminId) {
        jdbc.update("""
                INSERT INTO staff_access_request (user_id, previous_role, previous_enabled, requested_role, requested_enabled, requested_by,
                                                  created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, UTC_TIMESTAMP(6), TIMESTAMPADD(SECOND, ?, UTC_TIMESTAMP(6)))
                """, user.getId(), user.getRole().name(), user.isEnabled(), role.name(), enabled, adminId, props.accessRequestTtl().toSeconds());
        long id = Objects.requireNonNull(jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
        return lock(id);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AccessRequestView lock(long id) {
        return jdbc.query(SELECT + " WHERE r.id = ? FOR UPDATE OF r", ROW, id).stream().findFirst()
                .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "Access request not found: " + id));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AccessRequestView decide(long id, String status, String adminId) {
        jdbc.update("UPDATE staff_access_request SET status = ?, decided_by = ?, decided_at = UTC_TIMESTAMP(6) WHERE id = ?", status, adminId, id);
        return lock(id);
    }

    public List<AccessRequestView> list(String status) {
        if (!List.of("PENDING", "APPROVED", "REJECTED", "EXPIRED").contains(status)) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "status must be PENDING, APPROVED, REJECTED or EXPIRED");
        }
        return jdbc.query("SELECT * FROM (" + SELECT + ") q WHERE q.shown_status = ? ORDER BY q.id DESC LIMIT 200", ROW, status);
    }

    private static String utc(ResultSet rs, String column) throws SQLException {
        LocalDateTime time = rs.getObject(column, LocalDateTime.class);
        return time == null ? null : time.toInstant(ZoneOffset.UTC).toString();
    }
}
