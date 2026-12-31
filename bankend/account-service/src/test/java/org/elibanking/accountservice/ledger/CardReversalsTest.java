package org.elibanking.accountservice.ledger;

import org.elibanking.accountservice.TestcontainersConfiguration;
import org.elibanking.accountservice.dto.AccountResponse;
import org.elibanking.accountservice.dto.CreateAccountRequest;
import org.elibanking.accountservice.entity.AccountType;
import org.elibanking.accountservice.security.Caller;
import org.elibanking.accountservice.service.AccountService;
import org.elibanking.common.money.Money;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A chargeback or refund of a card deposit, with real MySQL. After each test, the books must agree. */
@SpringBootTest(properties = "account.opening-deposit.enabled=true")
@Import(TestcontainersConfiguration.class)
class CardReversalsTest {

    @Autowired
    CardReversals reversals;
    @Autowired
    AccountService accounts;
    @Autowired
    LedgerPostingService ledger;
    @Autowired
    ReconciliationService reconciliation;
    @Autowired
    JdbcTemplate jdbc;

    private final String dispute = "dp_" + UUID.randomUUID().toString().replace("-", "");

    @AfterEach
    void theBooksAgree() {
        List<String> issues = reconciliation.check().issues();
        assertTrue(issues.stream().noneMatch(issue -> issue.contains("card debt") || issue.contains("unbalanced")), () -> "issues: " + issues);
    }

    @Test
    void theMoneyIsTakenOnceAndTheAccountStaysOpenWhenItCanPay() {
        String account = open("1000.00");

        take(account, "400.00");
        take(account, "400.00");

        assertMoney("600.00", balance(account));
        assertMoney("0.00", owed());
        assertEquals("ACTIVE", status(account));
    }

    @Test
    void tenCopiesAtTheSameMomentTakeTheMoneyOnce() throws Exception {
        String account = open("1000.00");
        try (ExecutorService threads = Executors.newFixedThreadPool(10)) {
            Callable<Void> copy = () -> {
                try {
                    take(account, "400.00");
                } catch (RuntimeException lostTheRace) {
                    // wallet-service tries again, and then it finds the row
                }
                return null;
            };
            for (var done : threads.invokeAll(java.util.Collections.nCopies(10, copy))) {
                done.get();
            }
        }
        assertMoney("600.00", balance(account));
    }

    /** The usual trick: pay with a stolen card, move the money away, and leave the bank with the loss. */
    @Test
    void whenTheMoneyIsSpentTheRestIsADebtAndTheAccountIsBlocked() {
        String account = open("100.00");

        take(account, "400.00");

        assertMoney("0.00", balance(account));
        assertMoney("300.00", owed());
        assertEquals("BLOCKED", status(account));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE topic = 'account.activity'"
                + " AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.payload.action')) = 'CARD_REVERSED' AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.payload.accountNumber')) = ?",
                Integer.class, account), "the customer is told");
    }

    @Test
    void theDebtIsPaidFromMoneyThatArrivesLater() {
        String account = open("100.00");
        take(account, "400.00");

        credit(account, "50.00");
        reversals.collect();
        assertMoney("0.00", balance(account));
        assertMoney("250.00", owed());

        credit(account, "300.00");
        reversals.collect();
        reversals.collect();
        assertMoney("50.00", balance(account));
        assertMoney("0.00", owed());
    }

    @Test
    void aWonDisputeGivesBackWhatTheCustomerPaidAndEndsTheDebt() {
        String account = open("100.00");
        take(account, "400.00");

        giveBack(account, "400.00");
        giveBack(account, "400.00");

        assertMoney("100.00", balance(account));
        assertMoney("0.00", owed());
        assertEquals("BLOCKED", status(account), "two members of staff open it again, as always");
    }

    @Test
    void messagesInTheWrongOrderMoveNothing() {
        String account = open("1000.00");
        giveBack(account, "400.00");
        take(account, "400.00");
        assertMoney("1000.00", balance(account));
    }

    private void take(String account, String amount) {
        reversals.take(dispute, "dep-1", account, new BigDecimal(amount));
    }

    private void giveBack(String account, String amount) {
        reversals.giveBack(dispute, "dep-1", account, new BigDecimal(amount));
    }

    private void credit(String account, String amount) {
        long wallet = jdbc.queryForObject("SELECT ledger_account_id FROM accounts WHERE account_number = ?", Long.class, account);
        long clearing = jdbc.queryForObject("SELECT id FROM ledger_account WHERE code = 'PROVIDER_CLEARING:STRIPE:NGN'", Long.class);
        ledger.post(PostingRequest.of("DEPOSIT_CREDIT", "dep-" + UUID.randomUUID() + "-credit", List.of(
                new PostingLine(clearing, Side.DEBIT, Money.of(amount, "NGN")), new PostingLine(wallet, Side.CREDIT, Money.of(amount, "NGN")))));
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    private BigDecimal balance(String account) {
        return jdbc.queryForObject("SELECT balance FROM accounts WHERE account_number = ?", BigDecimal.class, account);
    }

    private BigDecimal owed() {
        return jdbc.queryForObject("SELECT owed FROM card_reversal WHERE reference = ?", BigDecimal.class, dispute);
    }

    private String status(String account) {
        return jdbc.queryForObject("SELECT account_status FROM accounts WHERE account_number = ?", String.class, account);
    }

    private String open(String deposit) {
        CreateAccountRequest request = new CreateAccountRequest();
        request.setAccountHolderName("Card Reversal Test");
        request.setEmail("card-reversal-" + UUID.randomUUID() + "@example.test");
        request.setPhone("081" + String.format("%08d", ThreadLocalRandom.current().nextLong(100_000_000L)));
        request.setAccountType(AccountType.SAVINGS);
        request.setInitialDeposit(new BigDecimal(deposit));
        AccountResponse opened = accounts.createAccount(request, Caller.internal());
        jdbc.update("UPDATE accounts SET owner_id = ? WHERE account_number = ?", UUID.randomUUID().toString(), opened.getAccountNumber());
        return opened.getAccountNumber();
    }
}
