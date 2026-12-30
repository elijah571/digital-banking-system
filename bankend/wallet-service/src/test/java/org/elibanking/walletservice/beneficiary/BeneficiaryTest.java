package org.elibanking.walletservice.beneficiary;

import org.elibanking.walletservice.TestTokens;
import org.elibanking.walletservice.TestcontainersConfiguration;
import org.elibanking.walletservice.client.PaymentServiceClient.Bank;
import org.elibanking.walletservice.enquiry.BankListService;
import org.elibanking.walletservice.enquiry.NameEnquiry;
import org.elibanking.walletservice.enquiry.NameEnquiryService;
import org.elibanking.walletservice.enquiry.NameEnquiryService.Result;
import org.elibanking.walletservice.exception.RequestRefusedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The saved beneficiaries stay after a sign-out, and nobody can see or remove those of another person. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BeneficiaryTest {

    private static final String PATH = "/api/v1/transfers/beneficiaries";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    BankListService banks;

    @MockitoBean
    NameEnquiryService enquiries;

    private final String user = "user-" + UUID.randomUUID();

    @BeforeEach
    void bankList() {
        when(banks.list()).thenReturn(List.of(new Bank("GTBank", "058"), new Bank("ELI-PAY", "999")));
        when(enquiries.enquire(user, "Test User", "058", "0123456785")).thenReturn(new Result("ref-1", "NGOZI ADA EZE", Instant.now()));
        when(enquiries.enquire(user, "Test User", "999", "2222222222")).thenReturn(new Result("ref-2", "Ada Obi", Instant.now()));
    }

    @Test
    void theBankSaysTheNameAndNotTheCustomer() throws Exception {
        mvc.perform(post(PATH).header("Authorization", token(user)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"My Landlord\",\"bankCode\":\"058\",\"accountNumber\":\"0123456785\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$[0].name").value("NGOZI ADA EZE"));
    }

    @Test
    void theCheckThatTheCustomerSawIsNotDoneAgain() throws Exception {
        NameEnquiry seen = new NameEnquiry();
        seen.setAccountName("NGOZI ADA EZE");
        when(enquiries.validate(user, "ref-9", "058", "0123456785")).thenReturn(seen);
        mvc.perform(post(PATH).header("Authorization", token(user)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bankCode\":\"058\",\"accountNumber\":\"0123456785\",\"nameEnquiryRef\":\"ref-9\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$[0].name").value("NGOZI ADA EZE"));
        verify(enquiries, never()).enquire(any(), any(), any(), any());
    }

    @Test
    void anAccountThatDoesNotExistIsNotSaved() throws Exception {
        when(enquiries.enquire(user, "Test User", "058", "0000000000"))
                .thenThrow(new RequestRefusedException(HttpStatus.UNPROCESSABLE_ENTITY, "We could not find an open account"));
        add(user, "058", "0000000000").andExpect(status().isUnprocessableContent());
        list(user).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void savesListsAndRemoves() throws Exception {
        add(user, "058", "0123456785").andExpect(status().isCreated());
        add(user, "999", "2222222222").andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].name").value("Ada Obi")).andExpect(jsonPath("$[0].own").value(true))
                .andExpect(jsonPath("$[1].bankName").value("GTBank")).andExpect(jsonPath("$[1].own").value(false));

        long id = jdbc.queryForObject("SELECT id FROM beneficiary WHERE user_id = ? AND bank_code = '058'", Long.class, user);
        mvc.perform(delete(PATH + "/" + id).header("Authorization", token(user))).andExpect(status().isNoContent());
        list(user).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void anotherPersonSeesNothingAndRemovesNothing() throws Exception {
        add(user, "058", "0123456785").andExpect(status().isCreated());
        String other = "user-" + UUID.randomUUID();
        long id = jdbc.queryForObject("SELECT id FROM beneficiary WHERE user_id = ?", Long.class, user);

        list(other).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(delete(PATH + "/" + id).header("Authorization", token(other))).andExpect(status().isNoContent());
        list(user).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void refusesADoubleAWrongBankAndAWrongNumber() throws Exception {
        add(user, "058", "0123456785").andExpect(status().isCreated());
        add(user, "058", "0123456785").andExpect(status().isConflict());
        add(user, "777", "0123456785").andExpect(status().isBadRequest());
        add(user, "058", "12345").andExpect(status().isBadRequest());
    }

    @Test
    void hasALimit() throws Exception {
        for (int i = 0; i < BeneficiaryController.MOST; i++) {
            jdbc.update("INSERT INTO beneficiary (user_id, name, bank_code, bank_name, account_number) VALUES (?, 'A', '058', 'GTBank', ?)",
                    user, "%010d".formatted(i));
        }
        add(user, "058", "9999999999").andExpect(status().isConflict());
    }

    private ResultActions add(String who, String bank, String number) throws Exception {
        return mvc.perform(post(PATH).header("Authorization", token(who)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"bankCode\":\"%s\",\"accountNumber\":\"%s\"}".formatted(bank, number)));
    }

    private ResultActions list(String who) throws Exception {
        return mvc.perform(get(PATH).header("Authorization", token(who))).andExpect(status().isOk());
    }

    private static String token(String user) {
        return "Bearer " + TestTokens.userToken(user, "USER", "Test User");
    }
}
