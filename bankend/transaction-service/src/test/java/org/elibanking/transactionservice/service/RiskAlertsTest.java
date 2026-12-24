package org.elibanking.transactionservice.service;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.elibanking.transactionservice.TestcontainersConfiguration;
import org.elibanking.transactionservice.client.AccountService;
import org.elibanking.transactionservice.client.LedgerClient;
import org.elibanking.transactionservice.security.UserTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Staff review a transfer that the security check stopped. A review moves no money, and it is final. */
@SpringBootTest(properties = {"transfer.pin-required=false", "internal-auth.private-key=" + TestServiceKeys.TRANSACTION,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS, "otp.hmac-key=transaction-service-test-otp-hmac-key-0123456789",
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC, "outbox.relay.enabled=false", "transfer.recovery.enabled=false"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RiskAlertsTest {

    private static final String PATH = "/api/v1/transactions";
    private static final String STAFF = UserTokens.of("staff-1", "ADMIN");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    AccountService accountService;

    @MockitoBean
    LedgerClient ledger;

    @Test
    void aReviewMovesTheAlertToTheDoneListAndMovesNoMoney() throws Exception {
        String id = transfer("FLAGGED", "customer-1");
        list(false, STAFF).andExpect(status().isOk()).andExpect(content().string(containsString(id)));

        review(id, "SAFE", "Customer+confirmed+by+phone", STAFF).andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("SAFE")).andExpect(jsonPath("$.reviewedBy").value("staff-1"))
                .andExpect(jsonPath("$.amount").value("750.00"));

        list(false, STAFF).andExpect(content().string(not(containsString(id))));
        list(true, STAFF).andExpect(content().string(containsString(id)));
        assertEquals("FLAGGED", jdbc.queryForObject("SELECT status FROM transactions WHERE id = ?", String.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM transaction_audit_log WHERE entity_id = ? AND action = 'RISK_ALERT_REVIEWED'"
                + " AND actor = 'staff-1'", Integer.class, id));
        verifyNoInteractions(ledger);
    }

    @Test
    void aReviewIsFinal() throws Exception {
        String id = transfer("FLAGGED", "customer-1");
        review(id, "FRAUD", "stolen+phone", STAFF).andExpect(status().isOk());

        review(id, "FRAUD", "stolen+phone", STAFF).andExpect(status().isOk());
        review(id, "SAFE", "changed+my+mind", STAFF).andExpect(status().isConflict());
        review(id, "FRAUD", "me+too", UserTokens.of("staff-2", "ADMIN")).andExpect(status().isConflict());
        assertThrows(DataAccessException.class, () -> jdbc.update("UPDATE transaction_risk_review SET outcome = 'SAFE' WHERE transaction_id = ?", id));
        assertThrows(DataAccessException.class, () -> jdbc.update("DELETE FROM transaction_risk_review WHERE transaction_id = ?", id));
    }

    @Test
    void onlyStaffWithThePermissionMayDecide() throws Exception {
        String id = transfer("FLAGGED", "customer-1");
        String customer = UserTokens.of("customer-1", "USER");
        String auditor = UserTokens.auditor("auditor-1");

        list(false, customer).andExpect(status().isForbidden());
        review(id, "SAFE", "mine", customer).andExpect(status().isForbidden());
        list(false, auditor).andExpect(status().isOk());
        review(id, "SAFE", "looks+fine", auditor).andExpect(status().isForbidden());
        review(id, "SAFE", "mine", UserTokens.of("customer-1", "ADMIN")).andExpect(status().isForbidden());
        mvc.perform(get(PATH + "/risk-alerts")).andExpect(status().isUnauthorized());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM transaction_risk_review WHERE transaction_id = ?", Integer.class, id));
    }

    @Test
    void onlyStoppedTransfersCanBeReviewed() throws Exception {
        review(transfer("COMPLETED", "customer-1"), "SAFE", "x", STAFF).andExpect(status().isConflict());
        review(transfer("PENDING_VERIFICATION", "customer-1"), "SAFE", "x", STAFF).andExpect(status().isConflict());
        review("no-such-transfer", "SAFE", "x", STAFF).andExpect(status().isNotFound());
        review(transfer("FLAGGED", "customer-1"), "MAYBE", "x", STAFF).andExpect(status().isBadRequest());
        review(transfer("FLAGGED", "customer-1"), "SAFE", "", STAFF).andExpect(status().isBadRequest());
    }

    private ResultActions list(boolean reviewed, String token) throws Exception {
        return mvc.perform(get(PATH + "/risk-alerts?limit=200&reviewed=" + reviewed).header("Authorization", "Bearer " + token));
    }

    private ResultActions review(String id, String outcome, String note, String token) throws Exception {
        return mvc.perform(post(java.net.URI.create(PATH + "/" + id + "/risk-review?outcome=" + outcome + "&note=" + note))
                .header("Authorization", "Bearer " + token));
    }

    private String transfer(String status, String sender) {
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO transactions (id, amount, created_at, description, receiver_account_number, reference_number,"
                + " sender_account_number, status, type, sender_user_id, held_at, verification_started_at) VALUES (?, 750.00, UTC_TIMESTAMP(6), 'Rent', '1000000002', ?,"
                + " '1000000001', ?, 'TRANSFER', ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", id, id, status, sender);
        return id;
    }
}
