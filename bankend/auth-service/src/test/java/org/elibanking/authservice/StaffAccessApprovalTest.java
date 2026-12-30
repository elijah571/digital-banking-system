package org.elibanking.authservice;

import com.jayway.jsonpath.JsonPath;
import org.elibanking.authservice.config.AdminSeeder;
import org.elibanking.common.testsupport.TestServiceKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Staff access needs two super admins, so one stolen admin login cannot make a second admin (ROLE-1). */
@SpringBootTest(properties = {
        "auth.private-key=" + TestServiceKeys.LOGIN,
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS,
        "auth.admin-email=first@seed.test", "auth.admin-password=First-Test-Password-1",
        "auth.second-admin-email=second@seed.test", "auth.second-admin-password=Second-Test-Password-2"
})
@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
class StaffAccessApprovalTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AdminSeeder seeder;

    private String first;
    private String second;
    private String third;

    @BeforeEach
    void admins() {
        first = user("ADMIN");
        second = user("ROLE_SUPER_ADMIN");
        third = user("ROLE_SUPER_ADMIN");
    }

    @Test
    void theFirstTwoSuperAdminsAreSeededOnce() {
        seeder.run(null);
        assertEquals(2L, jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email IN ('first@seed.test', 'second@seed.test') AND role = 'ADMIN'"
                + " AND enabled AND email_verified", Long.class));
    }

    /** The trick: a thief with one admin login makes his second account an admin, and approves his own payment with it. */
    @Test
    void oneAdminCannotMakeASecondAdmin() throws Exception {
        String partner = user("USER");
        long id = askFor(first, partner, "ADMIN");
        assertEquals("USER", role(partner), "nothing changes yet");
        assertEquals(403, decide(first, id, "approve").getStatus(), "not by the admin who asked");
        assertEquals(403, decide(partner, id, "approve").getStatus(), "not by the account itself, even with an admin token");
        assertEquals("USER", role(partner));

        assertEquals(200, decide(second, id, "approve").getStatus());
        assertEquals("ADMIN", role(partner));
        assertEquals(200, decide(second, id, "approve").getStatus(), "a second click changes nothing");
        assertEquals(409, decide(third, id, "approve").getStatus());
        assertEquals(List.of("STAFF_ACCESS_REQUESTED", "ADMIN_USER_ACCESS_UPDATED", "STAFF_ACCESS_APPROVED"),
                jdbc.queryForList("SELECT action FROM auth_audit_log WHERE entity_id = ? ORDER BY id", String.class, partner));
    }

    @Test
    void everyStaffRoleAndEveryReturnOfAccessNeedsApproval() throws Exception {
        for (String role : new String[]{"ROLE_TREASURY_APPROVER", "ROLE_CUSTOMER_SUPPORT", "ROLE_AUDITOR", "ROLE_SUPER_ADMIN"}) {
            assertEquals(202, patch(first, user("USER"), "{\"role\":\"" + role + "\"}").getStatus(), role);
        }
        assertEquals(202, patch(first, user("ROLE_AUDITOR"), "{\"role\":\"ROLE_SUPER_ADMIN\"}").getStatus(), "a bigger role");
        String locked = user("ROLE_SUPER_ADMIN");
        assertEquals(200, patch(first, locked, "{\"enabled\":false}").getStatus());
        assertEquals(202, patch(first, locked, "{\"enabled\":true}").getStatus(), "giving access back");
        assertFalse(enabled(locked));
        assertEquals(202, patch(first, user("USER"), "{\"role\":\"ADMIN\",\"enabled\":false}").getStatus(), "a role on a disabled user");
    }

    @Test
    void staffSearchTheUsersPageByPage() throws Exception {
        String person = user("USER");
        String colleague = user("ROLE_AUDITOR");
        String mark = "Find " + person.substring(0, 8);
        jdbc.update("UPDATE users SET full_name = CONCAT(?, ' B') WHERE id = ?", mark, person);
        jdbc.update("UPDATE users SET full_name = CONCAT(?, ' A'), enabled = b'0' WHERE id = ?", mark, colleague);
        String url = "/api/v1/users?page=0&q=" + mark.replace(" ", "%20");

        assertEquals(List.of(colleague, person), found(first, "ADMIN", url + "&sort=NAME"));
        assertEquals(List.of(person), found(first, "ADMIN", url + "&enabled=true"));
        assertEquals(List.of(person), found(first, "ADMIN", "/api/v1/users?page=0&q=" + person + "%40role"));
        assertEquals(List.of(), found(first, "ADMIN", "/api/v1/users?page=0&contacts=false&q=" + person + "%40role"), "emails stay hidden");
    }

    private List<String> found(String who, String role, String url) throws Exception {
        var answer = mvc.perform(request(HttpMethod.GET, java.net.URI.create(url))
                .header("Authorization", "Bearer " + TestTokens.userToken(who, role))).andReturn().getResponse();
        assertEquals(200, answer.getStatus(), answer.getContentAsString());
        List<String> ids = JsonPath.read(answer.getContentAsString(), "$[*].id");
        assertEquals(String.valueOf(ids.size()), answer.getHeader("X-Total-Count"));
        return ids;
    }

    @Test
    void takingAccessAwayWorksAtOnce() throws Exception {
        String staff = user("ROLE_AUDITOR");
        assertEquals(200, patch(first, staff, "{\"role\":\"USER\"}").getStatus());
        assertEquals("USER", role(staff));
        assertEquals(200, patch(first, second, "{\"enabled\":false}").getStatus(), "a stolen admin login is stopped at once");
        assertFalse(enabled(second));
        String customer = user("USER");
        assertEquals(200, patch(first, customer, "{\"enabled\":false}").getStatus());
        assertEquals(200, patch(first, customer, "{\"enabled\":true}").getStatus(), "a customer is not staff");
        assertEquals(409, patch(first, first, "{\"enabled\":false}").getStatus());
        assertEquals(409, patch(first, first, "{\"role\":\"USER\"}").getStatus());
    }

    /** A login token lives for some minutes. The database decides, so an admin who was stopped cannot use the rest of that time. */
    @Test
    void anAdminWhoWasStoppedCanNeitherAskNorApprove() throws Exception {
        String partner = user("USER");
        long byThief = askFor(first, partner, "ADMIN");
        long byThird = askFor(third, partner, "ROLE_AUDITOR");
        assertEquals(200, patch(second, first, "{\"enabled\":false}").getStatus());

        assertEquals(403, patch(first, partner, "{\"role\":\"ADMIN\"}").getStatus());
        assertEquals(403, patch(first, second, "{\"enabled\":false}").getStatus(), "he cannot stop the others");
        assertEquals(403, decide(first, byThird, "approve").getStatus());
        assertEquals(403, decide(second, byThief, "approve").getStatus(), "his old requests are dead");
        assertEquals("USER", role(partner));
    }

    @Test
    void aChangedOldOrRejectedRequestCannotBeApproved() throws Exception {
        String partner = user("USER");
        long stale = askFor(first, partner, "ROLE_AUDITOR");
        assertEquals(200, patch(third, partner, "{\"enabled\":false}").getStatus());
        assertEquals(409, decide(second, stale, "approve").getStatus(), "the user changed since the request");
        assertEquals(200, decide(first, stale, "reject").getStatus(), "the requester can take it back");
        assertEquals(409, decide(second, stale, "approve").getStatus());

        jdbc.update("INSERT INTO staff_access_request (user_id, previous_role, previous_enabled, requested_role, requested_enabled, requested_by, created_at,"
                + " expires_at) VALUES (?, 'USER', 0, 'ADMIN', 1, ?, UTC_TIMESTAMP(6) - INTERVAL 25 HOUR, UTC_TIMESTAMP(6) - INTERVAL 1 HOUR)", partner, first);
        long old = jdbc.queryForObject("SELECT MAX(id) FROM staff_access_request WHERE user_id = ?", Long.class, partner);
        MockHttpServletResponse late = decide(second, old, "approve");
        assertEquals(409, late.getStatus());
        assertTrue(late.getContentAsString().contains("EXPIRED"));
        assertEquals("USER", role(partner));
    }

    @Test
    void onlySuperAdminsSeeAndDecideRequests() throws Exception {
        String partner = user("USER");
        long id = askFor(first, partner, "ADMIN");
        assertEquals(id, askFor(first, partner, "ADMIN"), "the same request twice is one request");
        assertTrue(send(HttpMethod.GET, "/access-requests", TestTokens.userToken(second, "ADMIN"), null).getContentAsString().contains("\"id\":" + id + ","));
        for (String token : new String[]{TestTokens.userToken(user("USER"), "USER"), TestTokens.auditorToken(user("ROLE_AUDITOR"))}) {
            assertEquals(403, send(HttpMethod.GET, "/access-requests", token, null).getStatus());
            assertEquals(403, send(HttpMethod.POST, "/access-requests/" + id + "/approve", token, null).getStatus());
            assertEquals(403, send(HttpMethod.POST, "/access-requests/" + id + "/reject", token, null).getStatus());
        }
        assertEquals(401, send(HttpMethod.POST, "/access-requests/" + id + "/approve", null, null).getStatus());
        assertEquals(400, send(HttpMethod.POST, "/access-requests/abc/approve", TestTokens.userToken(second, "ADMIN"), null).getStatus());
        assertEquals(404, decide(second, 999_999_999L, "approve").getStatus());
        assertEquals(400, send(HttpMethod.GET, "/access-requests?status=x", TestTokens.userToken(second, "ADMIN"), null).getStatus());
    }

    @Test
    void approveAndRejectAtTheSameMomentGiveOneAnswer() throws Exception {
        String partner = user("USER");
        long id = askFor(first, partner, "ROLE_AUDITOR");
        List<Callable<Integer>> clicks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String admin = i % 2 == 0 ? second : third;
            String decision = i % 2 == 0 ? "approve" : "reject";
            clicks.add(() -> decide(admin, id, decision).getStatus());
        }
        try (ExecutorService pool = Executors.newFixedThreadPool(10)) {
            for (Future<Integer> click : pool.invokeAll(clicks)) {
                assertTrue(List.of(200, 409).contains(click.get()), "status " + click.get());
            }
        }
        String status = jdbc.queryForObject("SELECT status FROM staff_access_request WHERE id = ?", String.class, id);
        assertEquals("APPROVED".equals(status) ? "ROLE_AUDITOR" : "USER", role(partner));
    }

    @Test
    void theDatabaseRefusesAOneAdminApprovalAndAChangedRequest() throws Exception {
        String partner = user("USER");
        long id = askFor(first, partner, "ROLE_AUDITOR");
        for (String change : new String[]{"status = 'APPROVED'", "status = 'APPROVED', decided_by = requested_by",
                "status = 'APPROVED', decided_by = user_id", "requested_role = 'ADMIN'", "requested_by = 'x'", "expires_at = expires_at + INTERVAL 1 YEAR"}) {
            assertThrows(DataAccessException.class, () -> jdbc.update("UPDATE staff_access_request SET " + change + " WHERE id = ?", id), change);
        }
        assertThrows(DataAccessException.class, () -> jdbc.update("DELETE FROM staff_access_request WHERE id = ?", id));
    }

    @Test
    void aNewMemberOfStaffIsInvitedOnlyAfterASecondAdminApproves() throws Exception {
        String email = "grace-" + UUID.randomUUID() + "@gmail.com";
        String body = "{\"fullName\":\"Grace Bello\",\"email\":\"" + email + "\",\"role\":\"ROLE_CUSTOMER_SUPPORT\"}";
        assertEquals(403, send(HttpMethod.POST, "/staff", TestTokens.userToken(user("USER"), "USER"), body).getStatus());
        MockHttpServletResponse created = send(HttpMethod.POST, "/staff", TestTokens.userToken(first, "ADMIN"), body);
        assertEquals(202, created.getStatus(), created.getContentAsString());
        assertEquals(409, send(HttpMethod.POST, "/staff", TestTokens.userToken(first, "ADMIN"), body).getStatus(), "the email is taken now");

        String person = JsonPath.read(created.getContentAsString(), "$.userId");
        long id = ((Number) JsonPath.read(created.getContentAsString(), "$.id")).longValue();
        assertEquals("USER", role(person));
        assertEquals(0, invitations(person), "no email before the approval");
        assertEquals(403, decide(first, id, "approve").getStatus());

        assertEquals(200, decide(second, id, "approve").getStatus());
        assertEquals("ROLE_CUSTOMER_SUPPORT", role(person));
        assertEquals(1, invitations(person));
        assertEquals(400, send(HttpMethod.POST, "/staff", TestTokens.userToken(first, "ADMIN"),
                body.replace(email, "x" + email).replace("ROLE_CUSTOMER_SUPPORT", "USER")).getStatus(), "a customer is not staff");
    }

    private int invitations(String user) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM auth_tokens WHERE user_id = ? AND type = 'PASSWORD_RESET'", Integer.class, user);
    }

    private long askFor(String admin, String user, String role) throws Exception {
        MockHttpServletResponse response = patch(admin, user, "{\"role\":\"" + role + "\"}");
        assertEquals(202, response.getStatus(), response.getContentAsString());
        return ((Number) JsonPath.read(response.getContentAsString(), "$.id")).longValue();
    }

    private MockHttpServletResponse patch(String admin, String user, String body) throws Exception {
        return send(HttpMethod.PATCH, "/" + user, TestTokens.userToken(admin, "ADMIN"), body);
    }

    private MockHttpServletResponse decide(String admin, long id, String decision) throws Exception {
        return send(HttpMethod.POST, "/access-requests/" + id + "/" + decision, TestTokens.userToken(admin, "ADMIN"), null);
    }

    private MockHttpServletResponse send(HttpMethod method, String path, String token, String body) throws Exception {
        var call = request(method, "/api/v1/users" + path);
        if (token != null) {
            call.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            call.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(call).andReturn().getResponse();
    }

    private String role(String id) {
        return jdbc.queryForObject("SELECT role FROM users WHERE id = ?", String.class, id);
    }

    private boolean enabled(String id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT enabled FROM users WHERE id = ?", Boolean.class, id));
    }

    private String user(String role) {
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO users (id, created_at, email, email_verified, enabled, full_name, password_hash, role, updated_at)"
                + " VALUES (?, NOW(6), ?, b'1', b'1', 'Role Test', 'not-used', ?, NOW(6))", id, id + "@role.test", role);
        return id;
    }
}
