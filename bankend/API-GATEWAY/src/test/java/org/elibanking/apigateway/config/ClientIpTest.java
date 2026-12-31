package org.elibanking.apigateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;

import java.net.InetSocketAddress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** Each visitor needs an own limit, and nobody may choose the address that is counted. */
class ClientIpTest {

    private static final String WEB_SERVER = "172.18.0.13";

    @Test
    void behindOurWebServerTheAddressThatItWroteCounts() {
        assertEquals("203.0.113.7", behindWebServer("203.0.113.7"));
        assertNotEquals(behindWebServer("203.0.113.7"), behindWebServer("203.0.113.8"));
    }

    @Test
    void whatTheVisitorWroteBeforeItIsIgnored() {
        assertEquals("203.0.113.7", behindWebServer("1.2.3.4, 203.0.113.7"));
        assertEquals("203.0.113.7", behindWebServer("1.2.3.4", "203.0.113.7"));
    }

    @Test
    void withoutAWebServerTheHeaderIsIgnored() {
        assertEquals(WEB_SERVER, new ClientIp(false).of(request("1.2.3.4")));
    }

    @Test
    void aStrangeOrMissingHeaderFallsBackToTheConnection() {
        assertEquals(WEB_SERVER, behindWebServer("evil.example.com"));
        assertEquals(WEB_SERVER, behindWebServer(""));
        assertEquals(WEB_SERVER, behindWebServer());
        assertEquals(WEB_SERVER, behindWebServer("...."));
    }

    @Test
    void oneIpv6CustomerIsOneVisitor() {
        assertEquals(behindWebServer("2001:db8:1:2::1"), behindWebServer("2001:db8:1:2:ffff::9"));
        assertNotEquals(behindWebServer("2001:db8:1:2::1"), behindWebServer("2001:db8:1:3::1"));
    }

    private static String behindWebServer(String... forwardedFor) {
        return new ClientIp(true).of(request(forwardedFor));
    }

    private static MockServerHttpRequest request(String... forwardedFor) {
        return MockServerHttpRequest.get("/").remoteAddress(new InetSocketAddress(WEB_SERVER, 1234))
                .header("X-Forwarded-For", forwardedFor).build();
    }
}
