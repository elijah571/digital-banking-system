package org.elibanking.accountservice.ledger;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Read-only checks on the ledger (wallet-plan 3.2):
 * <ul>
 *   <li>each cached balance equals the signed sum of its journal lines, on the account's normal side;</li>
 *   <li>debits equal credits per currency across the whole journal;</li>
 *   <li>debits equal credits inside of each entry too, because two wrong entries can cancel each other out;</li>
 *   <li>no customer balance is below zero;</li>
 *   <li>money on its way ({@code TRANSFER_IN_FLIGHT}, {@code PAYOUT_PAYABLE}) arrives or goes back: no hold stays open for days, and
 *       each end has a hold with the same amount;</li>
 *   <li>the card debt in the ledger is what the customers still owe after chargebacks;</li>
 *   <li>while the expand phase lasts, {@code accounts.balance} equals its wallet's balance.</li>
 * </ul>
 */
@Service
public class ReconciliationService {

    private static final int SHOWN = 20;

    private final JdbcTemplate jdbc;
    private final Duration stuckAfter;

    public ReconciliationService(JdbcTemplate jdbc, @Value("${ledger.reconciliation.stuck-after:P3D}") Duration stuckAfter) {
        this.jdbc = jdbc;
        this.stuckAfter = stuckAfter;
    }

    public ReconciliationReport check() {
        List<String> issues = new ArrayList<>();

        List<Map<String, Object>> accounts = jdbc.queryForList("""
                SELECT la.id, la.type, la.balance,
                       COALESCE(SUM(CASE WHEN jl.direction = 'DEBIT'  THEN jl.amount END), 0) AS dr,
                       COALESCE(SUM(CASE WHEN jl.direction = 'CREDIT' THEN jl.amount END), 0) AS cr
                FROM ledger_account la
                LEFT JOIN journal_line jl ON jl.ledger_account_id = la.id
                GROUP BY la.id, la.type, la.balance
                """);
        for (Map<String, Object> row : accounts) {
            BigDecimal dr = (BigDecimal) row.get("dr");
            BigDecimal cr = (BigDecimal) row.get("cr");
            boolean debitNormal = "ASSET".equals(row.get("type")) || "EXPENSE".equals(row.get("type"));
            BigDecimal expected = debitNormal ? dr.subtract(cr) : cr.subtract(dr);
            BigDecimal stored = (BigDecimal) row.get("balance");
            if (stored.compareTo(expected) != 0) {
                issues.add("ledger_account " + row.get("id") + ": cached balance " + stored.toPlainString()
                        + " != signed lines " + expected.toPlainString());
            }
        }

        List<Map<String, Object>> currencies = jdbc.queryForList("""
                SELECT currency,
                       SUM(CASE WHEN direction = 'DEBIT'  THEN amount ELSE 0 END) AS dr,
                       SUM(CASE WHEN direction = 'CREDIT' THEN amount ELSE 0 END) AS cr
                FROM journal_line GROUP BY currency
                """);
        for (Map<String, Object> row : currencies) {
            BigDecimal dr = (BigDecimal) row.get("dr");
            BigDecimal cr = (BigDecimal) row.get("cr");
            if (dr.compareTo(cr) != 0) {
                issues.add("journal is unbalanced in " + row.get("currency") + ": debits " + dr.toPlainString()
                        + ", credits " + cr.toPlainString());
            }
        }

        List<Map<String, Object>> mirrors = jdbc.queryForList("""
                SELECT a.id, a.balance AS account_balance, la.balance AS wallet_balance
                FROM accounts a JOIN ledger_account la ON la.id = a.ledger_account_id
                WHERE a.balance <> la.balance
                """);
        for (Map<String, Object> row : mirrors) {
            issues.add("accounts " + row.get("id") + ": balance " + row.get("account_balance")
                    + " does not match its wallet " + row.get("wallet_balance"));
        }

        // Every account has a wallet (wallet-plan 3.4). An account without one cannot take admin adjustments or ledger
        // transfers, and the checks above never see it, so this check is what keeps the report from being blind to it.
        Long withoutWallet = jdbc.queryForObject("SELECT COUNT(*) FROM accounts WHERE ledger_account_id IS NULL", Long.class);
        if (withoutWallet != null && withoutWallet > 0) {
            issues.add(withoutWallet + " accounts have no ledger wallet");
        }

        checkEntries(issues);
        checkMoneyOnItsWay(issues);
        checkCardDebts(issues);
        return new ReconciliationReport(issues);
    }

    private void checkCardDebts(List<String> issues) {
        Map<String, Object> debt = jdbc.queryForMap("SELECT la.balance, (SELECT COALESCE(SUM(owed), 0) FROM card_reversal) AS owed"
                + " FROM ledger_account la WHERE la.code = ?", CardReversals.DEBT);
        if (((BigDecimal) debt.get("balance")).compareTo((BigDecimal) debt.get("owed")) != 0) {
            issues.add("card debt in the ledger is " + debt.get("balance") + ", but customers owe " + debt.get("owed"));
        }
    }

    private void checkEntries(List<String> issues) {
        jdbc.queryForList("""
                SELECT je.id FROM journal_entry je LEFT JOIN journal_line jl ON jl.entry_id = je.id
                GROUP BY je.id, jl.currency
                HAVING COUNT(jl.id) = 0 OR SUM(CASE WHEN jl.direction = 'DEBIT' THEN jl.amount ELSE -jl.amount END) <> 0 LIMIT ?
                """, Long.class, SHOWN).forEach(id -> issues.add("journal entry " + id + " is empty or unbalanced"));
        jdbc.queryForList("SELECT id FROM ledger_account WHERE owner_type = 'USER' AND balance < 0 LIMIT ?", Long.class, SHOWN)
                .forEach(id -> issues.add("ledger_account " + id + ": a customer balance is below zero"));
    }

    private void checkMoneyOnItsWay(List<String> issues) {
        jdbc.queryForList("""
                SELECT hold.idempotency_key FROM journal_entry hold
                WHERE hold.type IN ('TRANSFER_HOLD', 'OUTBOUND_HOLD') AND hold.idempotency_key LIKE '%-hold'
                  AND hold.created_at < TIMESTAMPADD(SECOND, -?, CURRENT_TIMESTAMP(6))
                  AND NOT EXISTS (SELECT 1 FROM journal_entry done WHERE done.idempotency_key IN (
                        CONCAT(LEFT(hold.idempotency_key, CHAR_LENGTH(hold.idempotency_key) - 5), '-final'),
                        CONCAT(LEFT(hold.idempotency_key, CHAR_LENGTH(hold.idempotency_key) - 5), '-settle'),
                        CONCAT(LEFT(hold.idempotency_key, CHAR_LENGTH(hold.idempotency_key) - 5), '-release')))
                ORDER BY hold.id LIMIT ?
                """, String.class, stuckAfter.toSeconds(), SHOWN)
                .forEach(key -> issues.add("money is stuck on its way: " + key + " did not arrive and did not go back"));
        jdbc.queryForList("""
                SELECT done.idempotency_key FROM journal_line paid
                JOIN ledger_account la ON la.id = paid.ledger_account_id AND la.code IN ('TRANSFER_IN_FLIGHT:NGN', 'PAYOUT_PAYABLE:NGN')
                JOIN journal_entry done ON done.id = paid.entry_id AND done.idempotency_key LIKE '%-final'
                LEFT JOIN journal_entry hold
                       ON hold.idempotency_key = CONCAT(LEFT(done.idempotency_key, CHAR_LENGTH(done.idempotency_key) - 6), '-hold')
                LEFT JOIN journal_line held ON held.entry_id = hold.id AND held.ledger_account_id = la.id AND held.direction = 'CREDIT'
                WHERE paid.direction = 'DEBIT' AND (held.id IS NULL OR held.amount <> paid.amount) LIMIT ?
                """, String.class, SHOWN)
                .forEach(key -> issues.add("a payment ended without a hold of the same amount: " + key));
    }
}
