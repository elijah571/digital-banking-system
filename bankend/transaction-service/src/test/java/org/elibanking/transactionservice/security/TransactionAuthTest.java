package org.elibanking.transactionservice.security;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.elibanking.common.security.ServiceTokens;
import org.elibanking.transactionservice.TestcontainersConfiguration;
import org.elibanking.transactionservice.client.AccountInfo;
import org.elibanking.transactionservice.client.AccountService;
import org.elibanking.transactionservice.client.LedgerClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * D8 (wallet-plan 3.7): transaction-service checks the user token itself, and X-User-* headers are never identity. The
 * gateway path is covered by the smoke test, which runs through it.
 */
@SpringBootTest(properties = {"transfer.pin-required=false", "internal-auth.private-key=" + TestServiceKeys.TRANSACTION,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS, "otp.hmac-key=transaction-service-test-otp-hmac-key-0123456789",
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC, "outbox.relay.enabled=false", "transfer.recovery.enabled=false"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TransactionAuthTest {

    private static final String PATH = "/api/v1/transactions";
    private static final String SENDER = "1000000001";
    private static final String BODY = "{\"senderAccountNumber\":\"" + SENDER + "\",\"receiverAccountNumber\":\"1000000002\","
            + "\"amount\":10.00,\"type\":\"TRANSFER\"}";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AccountService accountService;

    @MockitoBean
    LedgerClient ledger;

    @Test
    void aForgedUserIdHeaderWithNoTokenIsRefused() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                        .header("X-User-Id", "user-b").header("X-User-Role", "ADMIN"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(accountService);
    }

    @Test
    void anAuditorCannotSubmitATransfer() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                        .header("Authorization", "Bearer " + UserTokens.auditor("auditor-1")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(accountService);
        verifyNoInteractions(ledger);
    }

    @Test
    void aUserCannotTransferFromSomeoneElsesAccount() throws Exception {
        when(accountService.getAccount(SENDER)).thenReturn(new AccountInfo(SENDER, "user-b", "ACTIVE"));

        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                        .header("Authorization", "Bearer " + UserTokens.of("user-a", "USER")))
                .andExpect(status().isForbidden());
        verify(ledger, never()).post(any());
    }

    @Test
    void anAdminCannotTransferFromSomeoneElsesAccountEither() throws Exception {
        when(accountService.getAccount(SENDER)).thenReturn(new AccountInfo(SENDER, "user-b", "ACTIVE"));

        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                        .header("Authorization", "Bearer " + UserTokens.of("admin-1", "ADMIN")))
                .andExpect(status().isForbidden());
        verify(ledger, never()).post(any());
    }

    @Test
    void theOwnerCanTransferFromTheirOwnAccount() throws Exception {
        when(accountService.getAccount(SENDER)).thenReturn(new AccountInfo(SENDER, "user-a", "ACTIVE"));
        when(accountService.getAccount("1000000002")).thenReturn(new AccountInfo("1000000002", "user-b", "ACTIVE"));
        when(ledger.post(any())).thenReturn(new LedgerClient.LedgerEntryResponse(1L, false));

        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                        .header("Authorization", "Bearer " + UserTokens.of("user-a", "USER")))
                .andExpect(status().isCreated());
        verify(ledger).post(any());
    }

    @Test
    void listingEveryonesTransactionsIsAdminOnly() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());

        mvc.perform(get(PATH).header("Authorization", "Bearer " + UserTokens.of("user-a", "USER")))
                .andExpect(status().isForbidden());

        mvc.perform(get(PATH).header("Authorization", "Bearer " + UserTokens.of("admin-1", "ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    void aTokenWithNoSubjectIsRefused() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                        .header("Authorization", "Bearer " + UserTokens.withoutSubject()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(accountService);
    }

    @Test
    void internalAuditIsAvailableOnlyToWalletService() throws Exception {
        String walletToken = new ServiceTokens(TestServiceKeys.WALLET, "wallet-service", "transaction-service").token();
        String otherServiceToken = new ServiceTokens(TestServiceKeys.PAYMENT, "payment-service", "transaction-service").token();

        mvc.perform(get("/internal/v1/audit").header("Authorization", "Bearer " + walletToken))
                .andExpect(status().isOk());
        mvc.perform(get("/internal/v1/audit").header("Authorization", "Bearer " + otherServiceToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/v1/audit")).andExpect(status().isUnauthorized());
    }
}
