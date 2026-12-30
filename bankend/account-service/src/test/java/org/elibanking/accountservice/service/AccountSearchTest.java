package org.elibanking.accountservice.service;

import org.elibanking.accountservice.TestcontainersConfiguration;
import org.elibanking.accountservice.entity.Account;
import org.elibanking.accountservice.entity.AccountStatus;
import org.elibanking.accountservice.service.AccountSearch.Order;
import org.elibanking.accountservice.service.AccountSearch.Wanted;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Staff search all accounts, not only the newest ones. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class AccountSearchTest {

    @Autowired
    AccountSearch search;

    @Autowired
    JdbcTemplate jdbc;

    private final String mark = "Search" + UUID.randomUUID().toString().substring(0, 8);

    @BeforeEach
    void threeAccounts() {
        account("B", "ACTIVE", 300, 3);
        account("C", "BLOCKED", 100, 2);
        account("A", "ACTIVE", 200, 1);
    }

    @Test
    void sortsAndCutsIntoPages() {
        assertEquals(List.of("A", "C", "B"), names(all(mark), Order.NEWEST, 0, 20));
        assertEquals(List.of("B", "C", "A"), names(all(mark), Order.OLDEST, 0, 20));
        assertEquals(List.of("A", "B", "C"), names(all(mark), Order.NAME, 0, 20));
        assertEquals(List.of("B", "A", "C"), names(all(mark), Order.HIGHEST, 0, 20));
        assertEquals(List.of("C", "A", "B"), names(all(mark), Order.LOWEST, 0, 20));
        assertEquals(List.of("C"), names(all(mark), Order.NAME, 1, 2));
        assertEquals(3, search.find(all(mark), Order.NAME, 1, 2).getTotalElements());
    }

    @Test
    void filtersByStatusAndOwner() {
        assertEquals(List.of("C"), names(new Wanted(mark, true, AccountStatus.BLOCKED, null), Order.NAME, 0, 20));
        assertEquals(List.of("A", "B"), names(new Wanted(null, true, null, List.of(mark + "A", mark + "B")), Order.NAME, 0, 20));
    }

    @Test
    void looksInEmailsAndPhonesOnlyWhenAllowed() {
        String email = mark + "b@mail";
        assertEquals(List.of("B"), names(all(email), Order.NAME, 0, 20));
        assertEquals(List.of(), names(new Wanted(email, false, null, null), Order.NAME, 0, 20));
    }

    private static Wanted all(String text) {
        return new Wanted(text, true, null, null);
    }

    private List<String> names(Wanted wanted, Order order, int page, int size) {
        return search.find(wanted, order, page, size).map(Account::getAccountHolderName).map(name -> name.substring(name.length() - 1)).getContent();
    }

    private void account(String name, String status, int balance, int hoursAgo) {
        String ref = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO ledger_account (owner_type, owner_ref, type, currency) VALUES ('USER', ?, 'LIABILITY', 'NGN')", ref);
        long wallet = jdbc.queryForObject("SELECT id FROM ledger_account WHERE owner_ref = ?", Long.class, ref);
        jdbc.update("""
                INSERT INTO accounts (id, account_holder_name, account_number, account_status, account_type, balance, created_at,
                                      daily_transaction_limit, email, phone, updated_at, currency, ledger_account_id, owner_id)
                VALUES (?, ?, ?, ?, 'SAVINGS', ?, NOW(6) - INTERVAL ? HOUR, 100000.00, ?, ?, NOW(6), 'NGN', ?, ?)
                """, ref, mark + " " + name, String.format("%010d", ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L)), status,
                balance, hoursAgo, mark + name + "@mail.test", "084" + String.format("%08d", ThreadLocalRandom.current().nextLong(100_000_000L)),
                wallet, mark + name);
    }
}
