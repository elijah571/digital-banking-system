package org.elibanking.authservice;

import org.elibanking.authservice.entity.User;
import org.elibanking.authservice.service.AuthEventPublisher;
import org.elibanking.common.testsupport.TestServiceKeys;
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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A new customer confirms the email with a 6-digit code, against a real MySQL (Testcontainers, needs Docker). */
@SpringBootTest(properties = {
        "auth.private-key=" + TestServiceKeys.LOGIN,
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS,
        "auth.admin-email=",
        "auth.admin-password="
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class EmailCodeIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AuthEventPublisher events;

    private final String email = "person-" + UUID.randomUUID() + "@gmail.com";
    private final List<String> codes = new ArrayList<>();

    @BeforeEach
    void register() throws Exception {
        doAnswer(call -> codes.add(call.getArgument(1))).when(events).verificationRequested(any(User.class), any(), any(Duration.class));
        call("register", "{\"fullName\":\"Ada Obi\",\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}").andExpect(status().isCreated());
        assertEquals(1, codes.size());
        assertTrue(codes.getFirst().matches("[0-9]{6}"));
    }

    @Test
    void theRightCodeOpensTheAccountAndWorksOnce() throws Exception {
        login().andExpect(status().isForbidden());
        confirm(codes.getFirst()).andExpect(status().isOk());
        login().andExpect(status().isOk());
        confirm(codes.getFirst()).andExpect(status().isBadRequest());
    }

    @Test
    void theCodeIsNotStoredInClearText() {
        String stored = jdbc.queryForObject("SELECT code_hash FROM email_code WHERE user_id = (SELECT id FROM users WHERE email = ?)", String.class, email);
        assertTrue(stored.length() > 50 && !stored.contains(codes.getFirst()));
    }

    @Test
    void afterFiveWrongTriesTheRightCodeIsRefusedToo() throws Exception {
        for (int i = 0; i < 5; i++) confirm(wrong(codes.getFirst())).andExpect(status().isBadRequest());
        confirm(codes.getFirst()).andExpect(status().isBadRequest());
        login().andExpect(status().isForbidden());

        change("sent_at = sent_at - INTERVAL 31 SECOND");
        resend();
        confirm(codes.getLast()).andExpect(status().isOk());
    }

    @Test
    void anExpiredCodeIsRefused() throws Exception {
        change("expires_at = expires_at - INTERVAL 11 MINUTE");
        confirm(codes.getFirst()).andExpect(status().isBadRequest());
    }

    @Test
    void aNewCodeComesOnlyAfterThirtySecondsAndReplacesTheOldOne() throws Exception {
        resend();
        assertEquals(1, codes.size());

        change("sent_at = sent_at - INTERVAL 31 SECOND");
        resend();
        assertEquals(2, codes.size());
        if (!codes.getFirst().equals(codes.getLast())) confirm(codes.getFirst()).andExpect(status().isBadRequest());
        confirm(codes.getLast()).andExpect(status().isOk());
    }

    @Test
    void aPersonGetsAtMostFiveCodesAnHour() throws Exception {
        for (int i = 0; i < 8; i++) {
            change("sent_at = sent_at - INTERVAL 31 SECOND");
            resend();
        }
        assertEquals(5, codes.size());
        change("hour_started_at = hour_started_at - INTERVAL 61 MINUTE, sent_at = sent_at - INTERVAL 31 SECOND");
        resend();
        assertEquals(6, codes.size());
    }

    @Test
    void anUnknownEmailGetsTheSameAnswers() throws Exception {
        String known = confirm(wrong(codes.getFirst())).andReturn().getResponse().getContentAsString();
        String unknown = call("verify-email", "{\"email\":\"nobody@gmail.com\",\"code\":\"123456\"}")
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        assertEquals(known, unknown);
        call("resend-verification", "{\"email\":\"nobody@gmail.com\"}").andExpect(status().isOk());
        call("verify-email", "{\"email\":\"" + email + "\",\"code\":\"12a456\"}").andExpect(status().isBadRequest());
    }

    private void change(String set) {
        assertEquals(1, jdbc.update("UPDATE email_code SET " + set + " WHERE user_id = (SELECT id FROM users WHERE email = ?)", email));
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    private ResultActions confirm(String code) throws Exception {
        return call("verify-email", "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}");
    }

    private void resend() throws Exception {
        call("resend-verification", "{\"email\":\"" + email + "\"}").andExpect(status().isOk()).andExpect(jsonPath("$.message").isNotEmpty());
    }

    private ResultActions login() throws Exception {
        return call("login", "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");
    }

    private ResultActions call(String path, String body) throws Exception {
        return mvc.perform(post("/api/v1/auth/" + path).contentType(APPLICATION_JSON).content(body));
    }
}
