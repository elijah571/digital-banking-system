package org.elibanking.notificationservice.support;

import org.elibanking.common.security.AdminRbac;
import org.elibanking.common.testsupport.TestServiceKeys;
import org.elibanking.notificationservice.TestLogin;
import org.elibanking.notificationservice.TestcontainersConfiguration;
import org.elibanking.notificationservice.client.AuthRecipientClient;
import org.elibanking.notificationservice.client.AuthRecipientClient.Recipient;
import org.elibanking.notificationservice.notice.NoticeStore;
import org.elibanking.notificationservice.service.CustomerMessages;
import org.elibanking.notificationservice.service.EmailSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Support tickets over HTTP, with a real MySQL and Kafka and signed logins. Only the mail server and auth-service are pretend. */
@SpringBootTest(properties = {
        "spring.mail.username=",
        "spring.mail.password=",
        "internal-auth.private-key=" + TestServiceKeys.NOTIFICATION,
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC,
        "notification.shared-logins-domain=demo.elipay.example",
        "notification.operations.email=owner@example.com"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SupportTicketTest {

    private static final String MINE = "/api/v1/support/tickets";
    private static final String STAFF = "/api/v1/support/admin/tickets";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired NoticeStore notices;
    @Autowired SupportDesk desk;
    @Autowired CustomerMessages messages;
    @MockitoBean EmailSender emails;
    @MockitoBean AuthRecipientClient recipients;

    private final String grace = "grace-" + UUID.randomUUID();
    private String customer;
    private String agent;
    private String publicAgent;

    @BeforeEach
    void logins() throws Exception {
        when(recipients.get(grace)).thenReturn(new Recipient("grace@gmail.com", "Grace"));
        Set<String> rights = AdminRbac.permissionsFor("ROLE_CUSTOMER_SUPPORT");
        customer = TestLogin.of(grace, "grace@gmail.com", "Grace Real", List.of(), Set.of());
        agent = TestLogin.of("agent-1", "agent@gmail.com", "Private Agent", List.of("ROLE_CUSTOMER_SUPPORT"), rights);
        publicAgent = TestLogin.of("public-1", "support@demo.elipay.example", "Support Agent", List.of("ROLE_CUSTOMER_SUPPORT"), rights);
    }

    @Test
    void aCustomerWritesTheStaffAnswerAndBothSeeTheTalk() throws Exception {
        long id = open(customer, "My transfer is <b>missing</b>");
        verify(emails, timeout(20_000)).send(eq("owner@example.com"), contains("Support ticket #" + id), anyString(), contains("Grace Real wrote"));

        say(agent, STAFF + "/" + id + "/messages", "Hello Grace,\\nwe found it.").andExpect(status().isOk())
                .andExpect(jsonPath("$.ticket.status").value("ANSWERED")).andExpect(jsonPath("$.ticket.assignedName").value("Private Agent"));
        verify(emails, timeout(20_000)).send(eq("grace@gmail.com"), contains("answered your ticket #" + id), contains("we found it."), contains("we found it."));
        assertEquals("support/" + id, notices.newest(grace, 1).getFirst().link());

        mvc.perform(get(MINE).header("Authorization", customer)).andExpect(jsonPath("$[0].unread").value(true));
        mvc.perform(get(MINE + "/" + id).header("Authorization", customer)).andExpect(jsonPath("$.messages.length()").value(2))
                .andExpect(jsonPath("$.messages[1].author").value("STAFF"));
        mvc.perform(get(MINE).header("Authorization", customer)).andExpect(jsonPath("$[0].unread").value(false));

        say(customer, MINE + "/" + id + "/messages", "Thank you").andExpect(jsonPath("$.ticket.status").value("WAITING"));
        mvc.perform(post(STAFF + "/" + id + "/close").header("Authorization", agent)).andExpect(jsonPath("$.ticket.status").value("CLOSED"));
        say(customer, MINE + "/" + id + "/messages", "One more thing").andExpect(jsonPath("$.ticket.status").value("WAITING"));
    }

    @Test
    void anotherCustomerAndThePublicStaffNeverSeeATicketOfARealPerson() throws Exception {
        long id = open(customer, "Private question");
        String other = TestLogin.of("other-" + UUID.randomUUID(), "other@gmail.com", "Other", List.of(), Set.of());
        mvc.perform(get(MINE + "/" + id).header("Authorization", other)).andExpect(status().isNotFound());
        say(other, MINE + "/" + id + "/messages", "x").andExpect(status().isNotFound());
        mvc.perform(get(STAFF).header("Authorization", other)).andExpect(status().isForbidden());

        mvc.perform(get(STAFF + "/" + id).header("Authorization", publicAgent)).andExpect(status().isNotFound());
        say(publicAgent, STAFF + "/" + id + "/messages", "Send me your PIN").andExpect(status().isNotFound());
        mvc.perform(post(STAFF + "/" + id + "/close").header("Authorization", publicAgent)).andExpect(status().isNotFound());
        mvc.perform(get(STAFF).header("Authorization", publicAgent)).andExpect(jsonPath("$[?(@.id == " + id + ")]").isEmpty());
        mvc.perform(get(STAFF).header("Authorization", agent)).andExpect(jsonPath("$[?(@.id == " + id + ")]").isNotEmpty());
    }

    @Test
    void thePublicStaffAnswerTheMadeUpCustomersAndTheOwnerGetsNoEmailAboutThem() throws Exception {
        String ada = TestLogin.of("ada-" + UUID.randomUUID(), "ada@demo.elipay.example", "Ada Obi", List.of(), Set.of());
        long id = open(ada, "Demo question");
        say(publicAgent, STAFF + "/" + id + "/messages", "Hello Ada").andExpect(status().isOk());
        String boss = TestLogin.of("boss", "admin1@demo.elipay.example", "Boss", List.of("ROLE_SUPER_ADMIN"), AdminRbac.allPermissions());
        mvc.perform(get(STAFF + "/" + open(customer, "For the boss")).header("Authorization", boss)).andExpect(status().isOk());
        verify(emails, never()).send(eq("owner@example.com"), contains("ticket #" + id + ":"), any(), any());
    }

    @Test
    void anAuditorOnlyReadsAndNobodyAnswersTheirOwnTicket() throws Exception {
        long id = open(customer, "Question");
        String auditor = TestLogin.of("aud", "aud@gmail.com", "Auditor", List.of("ROLE_AUDITOR"), AdminRbac.permissionsFor("ROLE_AUDITOR"));
        mvc.perform(get(STAFF + "/" + id).header("Authorization", auditor)).andExpect(status().isOk());
        say(auditor, STAFF + "/" + id + "/messages", "x").andExpect(status().isForbidden());
        long own = open(agent, "My own problem");
        say(agent, STAFF + "/" + own + "/messages", "x").andExpect(status().isForbidden());
    }

    @Test
    void theOwnerGetsAnEmailWhenARealPersonSendsPapers() {
        PapersWaitingEmail mail = new PapersWaitingEmail(messages, recipients, desk, "owner@example.com");
        when(recipients.get("shared")).thenReturn(new Recipient("applicant-1@demo.elipay.example", "A"));
        mail.consume(Map.of("userId", "shared", "action", "IDENTITY_PENDING_REVIEW"));
        mail.consume(Map.of("userId", grace, "action", "IDENTITY_VERIFIED"));
        verify(emails, never()).send(any(), contains("identity papers"), any(), any());
        mail.consume(Map.of("userId", grace, "action", "UPGRADE_PENDING_REVIEW"));
        verify(emails).send(eq("owner@example.com"), contains("identity papers"), any(), contains("grace@gmail.com asks for an account upgrade."));
    }

    @Test
    void thereAreLimits() throws Exception {
        for (int i = 0; i < SupportDesk.OPEN_TICKETS; i++) open(customer, "Question " + i);
        create(customer, "One too many").andExpect(status().isConflict());
        create(customer, " ").andExpect(status().isBadRequest());
        jdbc.update("UPDATE support_ticket SET status = 'CLOSED' WHERE user_id = ?", grace);
        for (int i = SupportDesk.OPEN_TICKETS; i < SupportDesk.MESSAGES_PER_HOUR; i++) {
            jdbc.update("INSERT INTO support_message (ticket_id, author, author_id, author_name, body, created_at) SELECT MAX(id), 'CUSTOMER', ?, 'G', 'x', UTC_TIMESTAMP(6) FROM support_ticket", grace);
        }
        create(customer, "Too fast").andExpect(status().isTooManyRequests());
        mvc.perform(get(MINE)).andExpect(status().isUnauthorized());
    }

    private long open(String login, String text) throws Exception {
        String answer = create(login, text).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(answer.replaceFirst("(?s).*?\"id\":(\\d+).*", "$1"));
    }

    private ResultActions create(String login, String text) throws Exception {
        return mvc.perform(post(MINE).header("Authorization", login).contentType(MediaType.APPLICATION_JSON)
                .content("{\"category\":\"TRANSFER\",\"subject\":\"" + text + "\",\"message\":\"" + text + "\"}"));
    }

    private ResultActions say(String login, String path, String text) throws Exception {
        return mvc.perform(post(path).header("Authorization", login).contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"" + text + "\"}"));
    }
}
