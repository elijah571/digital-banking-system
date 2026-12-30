package org.elibanking.transactionservice.service;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.elibanking.transactionservice.TestcontainersConfiguration;
import org.elibanking.transactionservice.client.AccountService;
import org.elibanking.transactionservice.client.LedgerClient;
import org.elibanking.transactionservice.security.UserTokens;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Staff search all transfers, not only the newest ones. */
@SpringBootTest(properties = {"transfer.pin-required=false", "internal-auth.private-key=" + TestServiceKeys.TRANSACTION,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS, "otp.hmac-key=transaction-service-test-otp-hmac-key-0123456789",
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC, "outbox.relay.enabled=false", "transfer.recovery.enabled=false"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TransactionSearchTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    // Not used here. The same as in RiskAlertsTest, so both use one Spring context and one set of containers.
    @MockitoBean
    AccountService accountService;

    @MockitoBean
    LedgerClient ledger;

    private final String mark = "Rent " + UUID.randomUUID();

    @BeforeEach
    void transfers() {
        transfer("a", "COMPLETED", "300.00", 3);
        transfer("b", "FAILED", "100.00", 2);
        transfer("c", "COMPLETED", "200.00", 1);
    }

    @Test
    void sortsAndCutsIntoPages() throws Exception {
        search("").andExpect(header().string("X-Total-Count", "3")).andExpect(names("c", "b", "a"));
        search("&sort=OLDEST").andExpect(names("a", "b", "c"));
        search("&sort=HIGHEST").andExpect(names("a", "c", "b"));
        search("&sort=LOWEST").andExpect(names("b", "c", "a"));
        search("&limit=2").andExpect(header().string("X-Total-Count", "3")).andExpect(names("c", "b"));
        search("&limit=2&page=1").andExpect(names("a"));
    }

    @Test
    void filtersByStatusAndTreatsAPercentSignAsALetter() throws Exception {
        search("&status=COMPLETED").andExpect(header().string("X-Total-Count", "2")).andExpect(names("c", "a"));
        search("&status=FAILED,EXPIRED").andExpect(names("b"));
        find("q=" + mark.substring(5, 12) + "%25").andExpect(header().string("X-Total-Count", "0"));
    }

    @Test
    void onlyForStaffAndRefusesAnUnknownOrder() throws Exception {
        mvc.perform(get("/api/v1/transactions?page=0").header("Authorization", "Bearer " + UserTokens.of("customer-1", "USER")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/transactions?page=0&sort=password").header("Authorization", "Bearer " + UserTokens.of("staff-1", "ADMIN")))
                .andExpect(status().isBadRequest());
    }

    private ResultActions search(String more) throws Exception {
        return find("q=" + mark.replace(" ", "%20").toUpperCase() + (more.contains("page=") ? "" : "&page=0") + more);
    }

    private ResultActions find(String query) throws Exception {
        return mvc.perform(get(java.net.URI.create("/api/v1/transactions?" + query + (query.contains("page=") ? "" : "&page=0")))
                .header("Authorization", "Bearer " + UserTokens.of("staff-1", "ADMIN"))).andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultMatcher names(String... names) {
        return jsonPath("$[*].description", contains(java.util.Arrays.stream(names).map(name -> mark + " " + name).toArray()));
    }

    private void transfer(String name, String status, String amount, int hoursAgo) {
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO transactions (id, amount, created_at, description, receiver_account_number, reference_number,"
                + " sender_account_number, status, type) VALUES (?, ?, UTC_TIMESTAMP(6) - INTERVAL ? HOUR, ?, '1000000002', ?,"
                + " '1000000001', ?, 'TRANSFER')", id, amount, hoursAgo, mark + " " + name, id, status);
    }
}
