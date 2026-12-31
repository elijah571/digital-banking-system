package org.elibanking.accountservice.ledger;

import lombok.extern.slf4j.Slf4j;
import org.elibanking.accountservice.audit.AuditLogWriter;
import org.elibanking.accountservice.outbox.AccountActivityEvents;
import org.elibanking.accountservice.outbox.JsonStrings;
import org.elibanking.accountservice.service.AccountBlocks;
import org.elibanking.common.money.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Takes the money of a card deposit out of the account again, after a chargeback or a refund.
 *
 * <p>The customer may have spent it: that is the usual trick with a stolen card. A customer balance never goes below zero, so the account
 * pays what it has, and the rest is a debt in {@code CARD_DEBT:NGN}. Then the account is blocked, and two members of staff are needed to
 * open it again. When money arrives, {@link #collect()} takes the debt from it.
 *
 * <p>Each step is one transaction with the row in {@code card_reversal}, so a repeat finds the row and moves nothing. The order of locks
 * is always: the row, the ledger accounts by id, and then the account.
 */
@Slf4j
@Service
public class CardReversals {

    static final String DEBT = "CARD_DEBT:NGN";
    static final String ACTOR = "card-reversal";
    private static final String TAKEN = "TAKEN";
    private static final String GIVEN_BACK = "GIVEN_BACK";
    private static final int BATCH = 100;

    private record Reversal(String reference, String accountNumber, BigDecimal amount, BigDecimal owed, String state) {
    }

    private record Owner(String userId, long wallet) {
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final LedgerPostingService ledger;
    private final AccountBlocks blocks;
    private final AuditLogWriter audit;
    private final AccountActivityEvents activity;

    public CardReversals(JdbcTemplate jdbc, TransactionTemplate tx, LedgerPostingService ledger, AccountBlocks blocks,
                         AuditLogWriter audit, AccountActivityEvents activity) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.ledger = ledger;
        this.blocks = blocks;
        this.audit = audit;
        this.activity = activity;
    }

    /** Stripe took the money back. */
    public void take(String reference, String depositId, String accountNumber, BigDecimal amount) {
        tx.executeWithoutResult(status -> {
            if (locked(reference).isPresent()) {
                return;   // a repeat, or the money came back before this message arrived
            }
            Owner owner = owner(accountNumber);
            insert(reference, depositId, accountNumber, amount, TAKEN);
            BigDecimal pays = lockedBalance(owner.wallet()).min(amount);
            BigDecimal owed = amount.subtract(pays);
            List<PostingLine> lines = new ArrayList<>();
            add(lines, owner.wallet(), Side.DEBIT, pays);
            add(lines, system(DEBT), Side.DEBIT, owed);
            add(lines, system(CardDepositPostings.CLEARING_CODE), Side.CREDIT, amount);
            ledger.post(PostingRequest.of("CARD_REVERSAL", "card-reversal-" + reference, lines));
            setOwed(reference, owed);
            record("CARD_REVERSED", reference, accountNumber, amount, owed);
            activity.record("CARD_REVERSED", owner.userId(), accountNumber, amount.toPlainString(),
                    owed.signum() > 0 ? owed.toPlainString() : null);
            if (owed.signum() > 0) {
                blocks.block(accountNumber, ACTOR);
            }
        });
    }

    /** Stripe gave the money back: a won dispute, or a refund that failed. The debt goes first, and the customer gets what they paid. */
    public void giveBack(String reference, String depositId, String accountNumber, BigDecimal amount) {
        tx.executeWithoutResult(status -> {
            Optional<Reversal> found = locked(reference);
            if (found.isEmpty()) {
                insert(reference, depositId, accountNumber, amount, GIVEN_BACK);   // so a late "taken" moves nothing either
                return;
            }
            Reversal reversal = found.get();
            if (GIVEN_BACK.equals(reversal.state())) {
                return;
            }
            Owner owner = owner(reversal.accountNumber());
            BigDecimal paid = reversal.amount().subtract(reversal.owed());
            List<PostingLine> lines = new ArrayList<>();
            add(lines, system(CardDepositPostings.CLEARING_CODE), Side.DEBIT, reversal.amount());
            add(lines, system(DEBT), Side.CREDIT, reversal.owed());
            add(lines, owner.wallet(), Side.CREDIT, paid);
            ledger.post(PostingRequest.of("CARD_REVERSAL_RETURN", "card-reversal-" + reference + "-back", lines));
            jdbc.update("UPDATE card_reversal SET state = ?, owed = 0 WHERE reference = ?", GIVEN_BACK, reference);
            record("CARD_REVERSAL_GIVEN_BACK", reference, reversal.accountNumber(), reversal.amount(), BigDecimal.ZERO);
            activity.record("CARD_REVERSAL_GIVEN_BACK", owner.userId(), reversal.accountNumber(), paid.toPlainString(), null);
        });
    }

    /** Pays open debts from accounts that have money again. */
    @Scheduled(fixedDelayString = "${ledger.card-debt.collect-delay-ms:60000}")
    public void collect() {
        List<String> due = jdbc.queryForList("SELECT r.reference FROM card_reversal r JOIN accounts a ON a.account_number = r.account_number"
                + " WHERE r.owed > 0 AND a.balance > 0 ORDER BY r.id LIMIT ?", String.class, BATCH);
        for (String reference : due) {
            try {
                tx.executeWithoutResult(status -> collect(reference));
            } catch (RuntimeException e) {
                log.warn("Card debt {} was not collected this time: {}", reference, e.getClass().getSimpleName());
            }
        }
    }

    private void collect(String reference) {
        Reversal reversal = locked(reference).orElseThrow();
        if (reversal.owed().signum() == 0) {
            return;
        }
        Owner owner = owner(reversal.accountNumber());
        BigDecimal pays = lockedBalance(owner.wallet()).min(reversal.owed());
        if (pays.signum() <= 0) {
            return;
        }
        // The debt gets smaller with each payment, so the debt before it makes a key that is used once.
        ledger.post(PostingRequest.of("CARD_DEBT_PAID", "card-reversal-" + reference + "-owed-" + reversal.owed().toPlainString(), List.of(
                new PostingLine(owner.wallet(), Side.DEBIT, ngn(pays)),
                new PostingLine(system(DEBT), Side.CREDIT, ngn(pays)))));
        BigDecimal left = reversal.owed().subtract(pays);
        setOwed(reference, left);
        record("CARD_DEBT_PAID", reference, reversal.accountNumber(), pays, left);
        activity.record("CARD_DEBT_PAID", owner.userId(), reversal.accountNumber(), pays.toPlainString(),
                left.signum() > 0 ? left.toPlainString() : null);
    }

    private void insert(String reference, String depositId, String accountNumber, BigDecimal amount, String state) {
        jdbc.update("INSERT INTO card_reversal (reference, deposit_id, account_number, amount, state) VALUES (?, ?, ?, ?, ?)",
                reference, depositId, accountNumber, amount, state);
    }

    private void setOwed(String reference, BigDecimal owed) {
        jdbc.update("UPDATE card_reversal SET owed = ? WHERE reference = ?", owed, reference);
    }

    private Optional<Reversal> locked(String reference) {
        return jdbc.query("SELECT reference, account_number, amount, owed, state FROM card_reversal WHERE reference = ? FOR UPDATE",
                (rs, n) -> new Reversal(rs.getString(1), rs.getString(2), rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getString(5)),
                reference).stream().findFirst();
    }

    private Owner owner(String accountNumber) {
        return jdbc.query("SELECT owner_id, ledger_account_id FROM accounts WHERE account_number = ?",
                        (rs, n) -> new Owner(rs.getString(1), rs.getLong(2)), accountNumber).stream().findFirst()
                .orElseThrow(() -> new LedgerNotFoundException("no account for this card reversal"));
    }

    /** Locks every ledger account of the entry in the order that {@link LedgerPostingService} uses, so the two cannot deadlock. */
    private BigDecimal lockedBalance(long wallet) {
        jdbc.queryForList("SELECT id FROM ledger_account WHERE id IN (?, ?, ?) ORDER BY id FOR UPDATE", Long.class,
                wallet, system(DEBT), system(CardDepositPostings.CLEARING_CODE));
        return jdbc.queryForObject("SELECT balance FROM ledger_account WHERE id = ? FOR UPDATE", BigDecimal.class, wallet)
                .setScale(2, RoundingMode.DOWN);
    }

    private long system(String code) {
        return jdbc.queryForObject("SELECT id FROM ledger_account WHERE code = ?", Long.class, code);
    }

    private static void add(List<PostingLine> lines, long account, Side side, BigDecimal amount) {
        if (amount.signum() > 0) {
            lines.add(new PostingLine(account, side, ngn(amount)));
        }
    }

    private static Money ngn(BigDecimal amount) {
        return Money.of(amount, "NGN");
    }

    private void record(String action, String reference, String accountNumber, BigDecimal amount, BigDecimal owed) {
        audit.record(ACTOR, action, "ACCOUNT", accountNumber, null, "{\"reference\":" + JsonStrings.quote(reference) + ",\"amount\":"
                + JsonStrings.quote(amount.toPlainString()) + ",\"owed\":" + JsonStrings.quote(owed.toPlainString()) + "}");
    }
}
