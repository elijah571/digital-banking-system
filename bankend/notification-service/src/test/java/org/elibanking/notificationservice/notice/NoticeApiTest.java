package org.elibanking.notificationservice.notice;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.elibanking.notificationservice.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;

import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The bell, with a real MySQL and real signed login tokens (Testcontainers, needs Docker). */
@SpringBootTest(properties = {
        "spring.mail.username=",
        "spring.mail.password=",
        "internal-auth.private-key=" + TestServiceKeys.NOTIFICATION,
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC,
        "spring.kafka.listener.auto-startup=false"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class NoticeApiTest {

    private static final String PATH = "/api/v1/notifications";
    private static final Notice NOTICE = new Notice(Notice.Kind.MONEY_IN, "You received ₦5,000.00", "From account •••• 1111.");

    @Autowired MockMvc mvc;
    @Autowired NoticeStore store;
    @Autowired JdbcTemplate jdbc;

    private final String ada = "ada-" + UUID.randomUUID();
    private final String bola = "bola-" + UUID.randomUUID();

    @Test
    void aPersonSeesOnlyTheirOwnNoticesNewestFirst() throws Exception {
        store.save("e1", ada, NOTICE);
        store.save("e2", ada, new Notice(Notice.Kind.SECURITY, "Second", "x"));
        store.save("e3", bola, NOTICE);

        mvc.perform(get(PATH).header("Authorization", login(ada)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].title").value("Second"))
                .andExpect(jsonPath("$.items[1].title").value("You received ₦5,000.00"))
                .andExpect(jsonPath("$.items[1].kind").value("MONEY_IN"))
                .andExpect(jsonPath("$.items[1].read").value(false));
    }

    @Test
    void theSameEventIsShownOnce() {
        store.save("again", ada, NOTICE);
        store.save("again", ada, NOTICE);
        assertEquals(1, store.newest(ada, 50).size());
    }

    @Test
    void readingMarksOnlyWhatThePersonSawAndOnlyTheirOwn() throws Exception {
        store.save("r1", ada, NOTICE);
        store.save("r2", bola, NOTICE);
        long seen = store.newest(ada, 1).getFirst().id();
        store.save("r3", ada, NOTICE);

        mvc.perform(post(PATH + "/read").param("upTo", String.valueOf(seen + 1)).header("Authorization", login(ada))).andExpect(status().isNoContent());

        assertEquals(1, store.unread(ada));
        assertEquals(1, store.unread(bola));
    }

    @Test
    void withoutALoginThereIsNothing() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header("Authorization", "Bearer not-a-token")).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH + "/read").param("upTo", "1")).andExpect(status().isUnauthorized());
    }

    @Test
    void oldNoticesAreDeletedAfterNinetyDays() {
        store.save("old", ada, NOTICE);
        store.save("new", ada, NOTICE);
        jdbc.update("UPDATE notification SET created_at = UTC_TIMESTAMP(6) - INTERVAL 91 DAY WHERE event_id = 'old' AND user_id = ?", ada);
        store.deleteOld();
        assertEquals(1, store.newest(ada, 50).size());
    }

    private static String login(String userId) throws Exception {
        KeyFactory keys = KeyFactory.getInstance("EC");
        ECKey key = new ECKey.Builder(Curve.P_256, (ECPublicKey) keys.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(TestServiceKeys.LOGIN_PUBLIC))))
                .privateKey((ECPrivateKey) keys.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(TestServiceKeys.LOGIN)))).build();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("elibanking-auth").subject(userId).claim("role", "USER").claim("email", userId + "@gmail.com")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build();
        return "Bearer " + new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)))
                .encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.ES256).build(), claims)).getTokenValue();
    }
}
