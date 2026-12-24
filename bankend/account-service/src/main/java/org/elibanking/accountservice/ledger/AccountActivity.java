package org.elibanking.accountservice.ledger;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * What went in and out of all the accounts of one customer, read from the journal. It writes nothing.
 *
 * <p>Money that was held and then given back did not go out, so the hold and its release are both left out of the totals. Money that is
 * still held counts as out, because the customer cannot spend it. So for every month: money in minus money out is the change of the balance.
 */
@Service
public class AccountActivity {

    static final int MONTHS = 6;
    static final int MAX_MOVEMENTS = 200;
    /** Months start at midnight in Nigeria. The zone has no summer time, so the offset is the same all year. */
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Africa/Lagos");
    private static final String CURRENCY = "NGN";

    /** The two services end a hold under "...-hold" with a second entry under "...-final": a settle or a release. */
    private static final String FROM_OWN_ACCOUNTS = """
             FROM accounts a
             JOIN journal_line jl ON jl.ledger_account_id = a.ledger_account_id
             JOIN journal_entry je ON je.id = jl.entry_id
             LEFT JOIN journal_entry fin ON je.type IN ('TRANSFER_HOLD', 'OUTBOUND_HOLD')
                  AND fin.idempotency_key = CONCAT(LEFT(je.idempotency_key, CHAR_LENGTH(je.idempotency_key) - 5), '-final')
             WHERE a.owner_id = ? AND je.type NOT IN ('TRANSFER_RELEASE', 'OUTBOUND_RELEASE')
            """;

    public record Month(String month, String moneyIn, String moneyOut) {
    }

    /** One movement that is not a transfer between customers. transaction-service lists those, with their notes. */
    public record Movement(long entryId, String accountNumber, String type, String direction, String amount, String status,
                           Instant createdAt) {
    }

    /** @param months the last six months, oldest first; a month with no movement has zeros */
    public record View(String currency, List<Month> months, List<Movement> movements) {
    }

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AccountActivity(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.clock = Clock.systemUTC();
    }

    public View of(String ownerId) {
        return new View(CURRENCY, months(ownerId), movements(ownerId));
    }

    private List<Month> months(String ownerId) {
        YearMonth first = YearMonth.now(clock.withZone(BUSINESS_ZONE)).minusMonths(MONTHS - 1L);
        LocalDateTime from = LocalDateTime.ofInstant(first.atDay(1).atStartOfDay(BUSINESS_ZONE).toInstant(), ZoneOffset.UTC);
        Map<String, BigDecimal> totals = new HashMap<>();
        jdbc.query("SELECT DATE_FORMAT(DATE_ADD(je.created_at, INTERVAL 1 HOUR), '%Y-%m') AS month, jl.direction, SUM(jl.amount) AS total"
                        + FROM_OWN_ACCOUNTS
                        + " AND (fin.id IS NULL OR fin.type NOT IN ('TRANSFER_RELEASE', 'OUTBOUND_RELEASE')) AND je.created_at >= ?"
                        + " GROUP BY month, jl.direction",
                rs -> {
                    totals.put(rs.getString("month") + rs.getString("direction"), rs.getBigDecimal("total"));
                }, ownerId, from);
        return IntStream.range(0, MONTHS).mapToObj(i -> first.plusMonths(i).toString())
                .map(month -> new Month(month, total(totals, month + "CREDIT"), total(totals, month + "DEBIT"))).toList();
    }

    private static String total(Map<String, BigDecimal> totals, String key) {
        return LedgerApi.money(totals.getOrDefault(key, BigDecimal.ZERO), CURRENCY);
    }

    private List<Movement> movements(String ownerId) {
        return jdbc.query("SELECT je.id, a.account_number, je.type, jl.direction, jl.amount, je.created_at, fin.type AS final_type"
                        + FROM_OWN_ACCOUNTS + " AND je.type NOT IN ('TRANSFER_HOLD', 'TRANSFER_SETTLE') ORDER BY jl.id DESC LIMIT ?",
                (rs, n) -> new Movement(rs.getLong("id"), rs.getString("account_number"), rs.getString("type"),
                        "CREDIT".equals(rs.getString("direction")) ? "IN" : "OUT", LedgerApi.money(rs.getBigDecimal("amount"), CURRENCY),
                        status(rs.getString("type"), rs.getString("final_type")),
                        rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)),
                ownerId, MAX_MOVEMENTS);
    }

    private static String status(String type, String finalType) {
        if (!"OUTBOUND_HOLD".equals(type)) return "COMPLETED";
        if (finalType == null) return "PROCESSING";
        return "OUTBOUND_RELEASE".equals(finalType) ? "REFUNDED" : "COMPLETED";
    }
}
