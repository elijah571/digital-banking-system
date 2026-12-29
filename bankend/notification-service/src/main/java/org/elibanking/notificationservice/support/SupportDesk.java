package org.elibanking.notificationservice.support;

import org.elibanking.common.events.KafkaEventEnvelope;
import org.elibanking.notificationservice.notice.Notice;
import org.elibanking.notificationservice.notice.NoticeStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The support tickets. A customer writes, the staff answer, and each answer is a notice and an email for the customer.
 *
 * <p>In the public demo everybody can sign in as support staff. Such a login sees and answers only the tickets of the made-up customers
 * ({@code SHARED_LOGINS_DOMAIN}). Otherwise a stranger could read what real people write, and talk to them in the name of the bank.
 */
@Service
public class SupportDesk {

    static final int OPEN_TICKETS = 5;
    static final int MESSAGES_PER_HOUR = 30;
    private static final int LIST = 200;

    public enum Category { TRANSFER, CARD_DEPOSIT, WITHDRAWAL, ACCOUNT, IDENTITY, FRAUD, COMPLAINT, APP_PROBLEM, OTHER }

    public enum Status { WAITING, ANSWERED, CLOSED }

    /** @param publicLogin a demo login whose password everybody knows */
    public record Person(String id, String name, String email, boolean publicLogin) {
    }

    /** {@code unread} is for the customer: the staff wrote something new. */
    public record Ticket(long id, String customerId, String customerName, String customerEmail, String category, String subject, String status,
                         String assignedName, String createdAt, String updatedAt, boolean unread) {
    }

    public record Message(long id, String author, String authorName, String body, String createdAt) {
    }

    public record Conversation(Ticket ticket, List<Message> messages) {
    }

    /** Sent to the email topic after the database has saved everything. */
    public record EmailWanted(Map<String, Object> event) {
    }

    private static final String SELECT = "SELECT t.*, COALESCE((SELECT MAX(m.id) FROM support_message m WHERE m.ticket_id = t.id"
            + " AND m.author <> 'CUSTOMER'), 0) > t.seen_message AS unread FROM support_ticket t";
    private static final RowMapper<Ticket> TICKET = (rs, n) -> new Ticket(rs.getLong("id"), rs.getString("user_id"), rs.getString("user_name"),
            rs.getString("user_email"), rs.getString("category"), rs.getString("subject"), rs.getString("status"), rs.getString("assigned_name"),
            time(rs, "created_at"), time(rs, "updated_at"), rs.getBoolean("unread"));

    private final JdbcTemplate jdbc;
    private final NoticeStore notices;
    private final ApplicationEventPublisher events;
    private final String sharedDomain;

    public SupportDesk(JdbcTemplate jdbc, NoticeStore notices, ApplicationEventPublisher events,
                       @Value("${notification.shared-logins-domain:}") String sharedDomain) {
        this.jdbc = jdbc;
        this.notices = notices;
        this.events = events;
        this.sharedDomain = sharedDomain.trim().toLowerCase(Locale.ROOT);
    }

    /** True for an email of the public demo logins. */
    boolean isShared(String email) {
        return !sharedDomain.isEmpty() && (email == null || email.toLowerCase(Locale.ROOT).endsWith("@" + sharedDomain));
    }

    // ---------------------------------------------------------------- the customer

    @Transactional
    public Conversation open(Person customer, Category category, String subject, String text) {
        Integer open = jdbc.queryForObject("SELECT COUNT(*) FROM support_ticket WHERE user_id = ? AND status <> 'CLOSED'", Integer.class, customer.id());
        if (open != null && open >= OPEN_TICKETS) {
            throw refused(HttpStatus.CONFLICT, "You have " + OPEN_TICKETS + " open tickets. Please continue in one of them, or close one first.");
        }
        limitMessages(customer);
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement insert = connection.prepareStatement("INSERT INTO support_ticket (user_id, user_name, user_email, category, subject,"
                    + " status, created_at, updated_at) VALUES (?, ?, ?, ?, ?, 'WAITING', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", Statement.RETURN_GENERATED_KEYS);
            insert.setString(1, customer.id());
            insert.setString(2, customer.name());
            insert.setString(3, customer.email());
            insert.setString(4, category.name());
            insert.setString(5, subject.trim());
            return insert;
        }, key);
        long id = key.getKey().longValue();
        write(id, "CUSTOMER", customer, text);
        Ticket ticket = ticket(id);
        tell(ticket, "We got your message", "Ticket #" + id + ": " + ticket.subject() + ". Our support team will answer you here.", null);
        tellStaff(ticket, text);
        return conversation(ticket);
    }

    public List<Ticket> ofCustomer(Person customer) {
        return jdbc.query(SELECT + " WHERE t.user_id = ? ORDER BY t.updated_at DESC, t.id DESC LIMIT " + LIST, TICKET, customer.id());
    }

    /** Opening the talk means that the customer saw it. */
    @Transactional
    public Conversation readAsCustomer(Person customer, long id) {
        Ticket ticket = own(customer, id);
        jdbc.update("UPDATE support_ticket SET seen_message = COALESCE((SELECT MAX(id) FROM support_message WHERE ticket_id = ?), 0) WHERE id = ?", id, id);
        return conversation(ticket);
    }

    /** A new message opens a closed ticket again. */
    @Transactional
    public Conversation writeAsCustomer(Person customer, long id, String text) {
        own(customer, id);
        limitMessages(customer);
        write(id, "CUSTOMER", customer, text);
        jdbc.update("UPDATE support_ticket SET status = 'WAITING', closed_at = NULL, updated_at = UTC_TIMESTAMP(6) WHERE id = ?", id);
        tellStaff(ticket(id), text);
        return readAsCustomer(customer, id);
    }

    @Transactional
    public Conversation closeAsCustomer(Person customer, long id) {
        Ticket ticket = own(customer, id);
        close(ticket, customer.name() + " closed this ticket");
        return readAsCustomer(customer, id);
    }

    // ---------------------------------------------------------------- the staff

    /** The oldest waiting ticket first, because that customer waits the longest. The others: the newest first. */
    public List<Ticket> forStaff(Person staff, Status status) {
        StringBuilder sql = new StringBuilder(SELECT).append(" WHERE t.status = ?");
        List<Object> values = new ArrayList<>(List.of(status.name()));
        if (staff.publicLogin()) {
            sql.append(" AND t.user_email LIKE ?");
            values.add("%@" + sharedDomain);
        }
        sql.append(" ORDER BY t.updated_at ").append(status == Status.WAITING ? "ASC" : "DESC").append(", t.id LIMIT ").append(LIST);
        return jdbc.query(sql.toString(), TICKET, values.toArray());
    }

    public Conversation readAsStaff(Person staff, long id) {
        return conversation(forStaff(staff, id));
    }

    /** The first answer also makes this person the one who handles the ticket. */
    @Transactional
    public Conversation answer(Person staff, long id, String text) {
        Ticket ticket = notOwn(staff, forStaff(staff, id));
        write(id, "STAFF", staff, text);
        jdbc.update("UPDATE support_ticket SET status = 'ANSWERED', closed_at = NULL, updated_at = UTC_TIMESTAMP(6),"
                + " assigned_to = COALESCE(assigned_to, ?), assigned_name = COALESCE(assigned_name, ?) WHERE id = ?", staff.id(), staff.name(), id);
        tell(ticket, "Support answered you", "Ticket #" + id + ", " + ticket.subject() + ": " + text.trim(), "Support answered your ticket #" + id);
        return conversation(ticket(id));
    }

    @Transactional
    public Conversation take(Person staff, long id) {
        notOwn(staff, forStaff(staff, id));
        jdbc.update("UPDATE support_ticket SET assigned_to = ?, assigned_name = ? WHERE id = ?", staff.id(), staff.name(), id);
        return conversation(ticket(id));
    }

    @Transactional
    public Conversation closeAsStaff(Person staff, long id) {
        Ticket ticket = notOwn(staff, forStaff(staff, id));
        if (close(ticket, "Support closed this ticket")) {
            tell(ticket, "Your ticket is closed", "Ticket #" + id + ", " + ticket.subject() + ". Write in it again if you still need help.", "Your ticket #" + id + " is closed");
        }
        return conversation(ticket(id));
    }

    // ---------------------------------------------------------------- the parts

    private boolean close(Ticket ticket, String note) {
        int changed = jdbc.update("UPDATE support_ticket SET status = 'CLOSED', closed_at = UTC_TIMESTAMP(6), updated_at = UTC_TIMESTAMP(6)"
                + " WHERE id = ? AND status <> 'CLOSED'", ticket.id());
        if (changed == 1) {
            jdbc.update("INSERT INTO support_message (ticket_id, author, author_id, author_name, body, created_at)"
                    + " VALUES (?, 'SYSTEM', NULL, 'Eli-Pay', ?, UTC_TIMESTAMP(6))", ticket.id(), note);
        }
        return changed == 1;
    }

    private void write(long ticketId, String author, Person person, String text) {
        jdbc.update("INSERT INTO support_message (ticket_id, author, author_id, author_name, body, created_at) VALUES (?, ?, ?, ?, ?, UTC_TIMESTAMP(6))",
                ticketId, author, person.id(), person.name(), text.trim());
    }

    private void limitMessages(Person customer) {
        Integer lastHour = jdbc.queryForObject("SELECT COUNT(*) FROM support_message WHERE author_id = ? AND created_at > UTC_TIMESTAMP(6) - INTERVAL 1 HOUR",
                Integer.class, customer.id());
        if (lastHour != null && lastHour >= MESSAGES_PER_HOUR) {
            throw refused(HttpStatus.TOO_MANY_REQUESTS, "You sent many messages. Please wait a little before you write again.");
        }
    }

    private Conversation conversation(Ticket ticket) {
        return new Conversation(ticket, jdbc.query("SELECT id, author, author_name, body, created_at FROM support_message WHERE ticket_id = ? ORDER BY id",
                (rs, n) -> new Message(rs.getLong("id"), rs.getString("author"), rs.getString("author_name"), rs.getString("body"), time(rs, "created_at")),
                ticket.id()));
    }

    private Ticket ticket(long id) {
        return jdbc.query(SELECT + " WHERE t.id = ?", TICKET, id).stream().findFirst().orElseThrow(SupportDesk::notFound);
    }

    /** The ticket of somebody else looks like one that does not exist. */
    private Ticket own(Person customer, long id) {
        Ticket ticket = ticket(id);
        if (!ticket.customerId().equals(customer.id())) throw notFound();
        return ticket;
    }

    private Ticket forStaff(Person staff, long id) {
        Ticket ticket = ticket(id);
        if (staff.publicLogin() && !isShared(ticket.customerEmail())) throw notFound();
        return ticket;
    }

    private static Ticket notOwn(Person staff, Ticket ticket) {
        if (ticket.customerId().equals(staff.id())) {
            throw refused(HttpStatus.FORBIDDEN, "This is your own ticket, so another member of staff must handle it");
        }
        return ticket;
    }

    /** @param emailSubject null for only a notice */
    private void tell(Ticket ticket, String title, String text, String emailSubject) {
        String event = UUID.randomUUID().toString();
        notices.save(event, ticket.customerId(), new Notice(Notice.Kind.SUPPORT, title, text, "support/" + ticket.id()));
        if (emailSubject != null) email(Map.of("userId", ticket.customerId(), "title", emailSubject, "text", text));
    }

    private void tellStaff(Ticket ticket, String text) {
        if (!isShared(ticket.customerEmail())) {
            email(Map.of("staff", true, "title", "Support ticket #" + ticket.id() + ": " + ticket.subject(),
                    "text", ticket.customerName() + " wrote: " + text.trim()));
        }
    }

    private void email(Map<String, Object> payload) {
        events.publishEvent(new EmailWanted(KafkaEventEnvelope.wrap(SupportEmails.TOPIC, payload, null)));
    }

    private static String time(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, LocalDateTime.class).toInstant(ZoneOffset.UTC).toString();
    }

    private static ResponseStatusException notFound() {
        return refused(HttpStatus.NOT_FOUND, "This ticket does not exist");
    }

    private static ResponseStatusException refused(HttpStatus status, String why) {
        return new ResponseStatusException(status, why);
    }
}
