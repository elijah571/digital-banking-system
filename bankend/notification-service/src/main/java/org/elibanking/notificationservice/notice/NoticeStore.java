package org.elibanking.notificationservice.notice;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/** The notices of each person, newest first. They are kept for 90 days. */
@Repository
@EnableScheduling
public class NoticeStore {

    private static final int DAYS_KEPT = 90;

    public record Saved(long id, String kind, String title, String message, String createdAt, boolean read, String link) {
    }

    private final JdbcTemplate jdbc;

    public NoticeStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The same event for the same person is saved once. */
    public void save(String eventId, String userId, Notice notice) {
        jdbc.update("INSERT INTO notification (event_id, user_id, kind, title, message, link, created_at) VALUES (?, ?, ?, ?, ?, ?, UTC_TIMESTAMP(6))"
                        + " ON DUPLICATE KEY UPDATE id = id",
                eventId, userId, notice.kind().name(), cut(notice.title(), 100), cut(notice.message(), 500), notice.link());
    }

    public List<Saved> newest(String userId, int limit) {
        return jdbc.query("SELECT id, kind, title, message, created_at, read_at, link FROM notification WHERE user_id = ? ORDER BY id DESC LIMIT ?",
                (rs, n) -> new Saved(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getObject(5, LocalDateTime.class).toInstant(ZoneOffset.UTC).toString(), rs.getObject(6) != null, rs.getString(7)),
                userId, Math.clamp(limit, 1, 100));
    }

    public int unread(String userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE user_id = ? AND read_at IS NULL", Integer.class, userId);
    }

    /** Up to the newest one that the person saw, so a notice that arrives at the same moment stays unread. */
    public void markRead(String userId, long upToId) {
        jdbc.update("UPDATE notification SET read_at = UTC_TIMESTAMP(6) WHERE user_id = ? AND id <= ? AND read_at IS NULL", userId, upToId);
    }

    public void markOneRead(String userId, long id) {
        jdbc.update("UPDATE notification SET read_at = UTC_TIMESTAMP(6) WHERE user_id = ? AND id = ? AND read_at IS NULL", userId, id);
    }

    /** A notice of another person, or one that is gone, changes nothing. */
    public void delete(String userId, long id) {
        jdbc.update("DELETE FROM notification WHERE user_id = ? AND id = ?", userId, id);
    }

    /** Up to the newest one that the person saw, so a notice that arrives at the same moment stays. */
    public void deleteAll(String userId, long upToId) {
        jdbc.update("DELETE FROM notification WHERE user_id = ? AND id <= ?", userId, upToId);
    }

    @Scheduled(cron = "0 40 2 * * *")
    void deleteOld() {
        jdbc.update("DELETE FROM notification WHERE created_at < UTC_TIMESTAMP(6) - INTERVAL " + DAYS_KEPT + " DAY");
    }

    private static String cut(String text, int length) {
        return text.length() <= length ? text : text.substring(0, length - 1) + "…";
    }
}
