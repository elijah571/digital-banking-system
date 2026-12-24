package org.elibanking.accountservice.ledger;

import org.elibanking.accountservice.TestTokens;
import org.elibanking.accountservice.TestcontainersConfiguration;
import org.elibanking.common.money.Money;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Money in and out comes from the journal, and it agrees with the balance. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AccountActivityTest {

    @Autowired AccountActivity activity;
    @Autowired LedgerPostingService ledger;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    private final String owner = "owner-" + UUID.randomUUID();

    @Test
    void refundedMoneyDidNotGoOutAndTheTotalsAgreeWithTheBalance() {
        String one = wallet(owner);
        String two = wallet(owner);
        post("DEPOSIT_CREDIT", "dep-" + UUID.randomUUID() + "-credit", one, Side.CREDIT, "1000.00");
        post("TRANSFER_SETTLE", "tx-" + UUID.randomUUID() + "-final", two, Side.CREDIT, "50.00");   // received
        String paid = "tx-" + UUID.randomUUID();
        post("TRANSFER_HOLD", paid + "-hold", one, Side.DEBIT, "200.00");
        system("TRANSFER_SETTLE", paid + "-final", "200.00");
        String refunded = "tx-" + UUID.randomUUID();
        post("TRANSFER_HOLD", refunded + "-hold", one, Side.DEBIT, "300.00");
        post("TRANSFER_RELEASE", refunded + "-final", one, Side.CREDIT, "300.00");
        post("OUTBOUND_HOLD", "out-" + number() + "-hold", one, Side.DEBIT, "70.00");               // still on its way

        AccountActivity.Month now = activity.of(owner).months().getLast();

        assertEquals("1050.00", now.moneyIn());
        assertEquals("270.00", now.moneyOut());
        BigDecimal balances = jdbc.queryForObject("SELECT SUM(la.balance) FROM accounts a JOIN ledger_account la"
                + " ON la.id = a.ledger_account_id WHERE a.owner_id = ?", BigDecimal.class, owner);
        assertEquals(0, new BigDecimal(now.moneyIn()).subtract(new BigDecimal(now.moneyOut())).compareTo(balances));
    }

    @Test
    void movementsShowDepositsAndPayoutsWithTheirStatusAndLeaveTransfersOut() {
        String account = wallet(owner);
        post("DEPOSIT_CREDIT", "dep-" + UUID.randomUUID() + "-credit", account, Side.CREDIT, "1000.00");
        post("TRANSFER_HOLD", "tx-" + UUID.randomUUID() + "-hold", account, Side.DEBIT, "10.00");
        String done = "out-" + number();
        post("OUTBOUND_HOLD", done + "-hold", account, Side.DEBIT, "20.00");
        system("OUTBOUND_SETTLE", done + "-final", "20.00");
        String back = "out-" + number();
        post("OUTBOUND_HOLD", back + "-hold", account, Side.DEBIT, "30.00");
        post("OUTBOUND_RELEASE", back + "-final", account, Side.CREDIT, "30.00");
        post("OUTBOUND_HOLD", "out-" + number() + "-hold", account, Side.DEBIT, "40.00");

        List<String> rows = activity.of(owner).movements().stream()
                .map(m -> m.type() + " " + m.direction() + " " + m.amount() + " " + m.status()).toList();

        assertEquals(List.of("OUTBOUND_HOLD OUT 40.00 PROCESSING", "OUTBOUND_HOLD OUT 30.00 REFUNDED",
                "OUTBOUND_HOLD OUT 20.00 COMPLETED", "DEPOSIT_CREDIT IN 1000.00 COMPLETED"), rows);
    }

    @Test
    void aMonthStartsAtMidnightInNigeriaAndEmptyMonthsHaveZeros() {
        String account = wallet(owner);
        YearMonth thisMonth = YearMonth.now(ZoneId.of("Africa/Lagos"));
        LocalDateTime midnightInLagos = thisMonth.atDay(1).atStartOfDay().minusHours(1);   // as UTC, which the database keeps
        insertAt(account, "7.00", midnightInLagos.minusSeconds(1));
        insertAt(account, "5.00", midnightInLagos);
        insertAt(account, "9.00", midnightInLagos.minusMonths(8));   // too old to show

        List<AccountActivity.Month> months = activity.of(owner).months();

        assertEquals(6, months.size());
        assertEquals(new AccountActivity.Month(thisMonth.toString(), "5.00", "0.00"), months.get(5));
        assertEquals(new AccountActivity.Month(thisMonth.minusMonths(1).toString(), "7.00", "0.00"), months.get(4));
        assertEquals(new AccountActivity.Month(thisMonth.minusMonths(5).toString(), "0.00", "0.00"), months.getFirst());
    }

    @Test
    void everybodySeesOnlyTheirOwnMoney() throws Exception {
        post("DEPOSIT_CREDIT", "dep-" + UUID.randomUUID() + "-credit", wallet(owner), Side.CREDIT, "1000.00");

        mvc.perform(get("/api/v1/accounts/me/activity")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/accounts/me/activity").header("Authorization", "Bearer " + TestTokens.userToken(owner, "USER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.movements.length()").value(1))
                .andExpect(jsonPath("$.months[5].moneyIn").value("1000.00"));
        mvc.perform(get("/api/v1/accounts/me/activity").header("Authorization", "Bearer " + TestTokens.userToken("someone-else", "USER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.movements.length()").value(0))
                .andExpect(jsonPath("$.months[5].moneyIn").value("0.00"));
    }

    // ------------------------------------------------------------------ helpers

    private static long number() {
        return ThreadLocalRandom.current().nextLong(1_000_000_000L, 10_000_000_000L);
    }

    private String wallet(String ownerId) {
        String number = String.valueOf(number());
        String ref = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO ledger_account (owner_type, owner_ref, type, currency) VALUES ('USER', ?, 'LIABILITY', 'NGN')", ref);
        jdbc.update("""
                INSERT INTO accounts (id, account_holder_name, account_number, account_status, account_type, balance, created_at,
                                      daily_transaction_limit, email, phone, updated_at, currency, ledger_account_id, owner_id)
                SELECT ?, 'Activity Test', ?, 'ACTIVE', 'SAVINGS', 0.00, NOW(6), 100000.00, ?, ?, NOW(6), 'NGN', id, ?
                FROM ledger_account WHERE owner_ref = ?
                """, UUID.randomUUID().toString(), number, ref + "@example.test", "085" + number, ownerId, ref);
        return number;
    }

    private long ledgerId(String account) {
        return jdbc.queryForObject("SELECT ledger_account_id FROM accounts WHERE account_number = ?", Long.class, account);
    }

    private long systemId() {
        return jdbc.queryForObject("SELECT id FROM ledger_account WHERE code = 'PAYOUT_PAYABLE:NGN'", Long.class);
    }

    private void post(String type, String key, String account, Side side, String amount) {
        Money money = Money.of(amount, "NGN");
        ledger.post(PostingRequest.of(type, key, List.of(new PostingLine(ledgerId(account), side, money),
                new PostingLine(systemId(), side == Side.CREDIT ? Side.DEBIT : Side.CREDIT, money))));
    }

    /** The second half of a hold that was paid: it does not touch the customer's wallet. */
    private void system(String type, String key, String amount) {
        long clearing = jdbc.queryForObject("SELECT id FROM ledger_account WHERE code = 'PROVIDER_CLEARING:STRIPE:NGN'", Long.class);
        ledger.post(PostingRequest.of(type, key, List.of(new PostingLine(systemId(), Side.DEBIT, Money.of(amount, "NGN")),
                new PostingLine(clearing, Side.CREDIT, Money.of(amount, "NGN")))));
    }

    /** A balanced entry with a time of its own. The balances move with it, so the shared ledger stays reconciled. */
    private void insertAt(String account, String amount, LocalDateTime createdAt) {
        String key = "old-" + UUID.randomUUID();
        jdbc.update("INSERT INTO journal_entry (type, idempotency_key, created_at) VALUES ('DEPOSIT_CREDIT', ?, ?)", key, createdAt);
        long entry = jdbc.queryForObject("SELECT id FROM journal_entry WHERE idempotency_key = ?", Long.class, key);
        jdbc.update("INSERT INTO journal_line (entry_id, ledger_account_id, direction, amount, currency) VALUES (?, ?, 'CREDIT', ?, 'NGN'), (?, ?, 'DEBIT', ?, 'NGN')",
                entry, ledgerId(account), amount, entry, systemId(), amount);
        jdbc.update("UPDATE ledger_account SET balance = balance + ? WHERE id = ?", amount, ledgerId(account));
        jdbc.update("UPDATE ledger_account SET balance = balance - ? WHERE id = ?", amount, systemId());
    }
}
