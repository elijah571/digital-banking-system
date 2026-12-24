package org.elibanking.paymentservice.client;

import org.elibanking.common.security.ServiceKeys;
import org.elibanking.common.testsupport.TestServiceKeys;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import org.elibanking.common.security.ServiceTokens;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class AccountClientTest {

    @Test
    void theAccountLookupCarriesAServiceTokenNamingPaymentService() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AccountClient client = new AccountClient(builder, "http://account.test",
                new ServiceTokens(TestServiceKeys.PAYMENT, "payment-service", "account-service"));

        server.expect(requestTo("http://account.test/api/v1/accounts/1234567890"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(request -> {
                    try {
                        assertServiceToken(request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION));
                    } catch (Exception e) {
                        throw new AssertionError("the request did not carry a valid service token", e);
                    }
                })
                .andRespond(withSuccess("{\"accountNumber\":\"1234567890\",\"ownerId\":\"user-1\",\"status\":\"ACTIVE\"}",
                        MediaType.APPLICATION_JSON));

        assertEquals("user-1", client.getAccount("1234567890").ownerId());
        server.verify();
    }

    @Test
    void forwardsTheCurrentRequestIdToAccountService() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AccountClient client = new AccountClient(builder, "http://account.test",
                new ServiceTokens(TestServiceKeys.PAYMENT, "payment-service", "account-service"));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Request-Id", "gateway-request-42");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            server.expect(requestTo("http://account.test/api/v1/accounts/1234567890"))
                    .andExpect(method(HttpMethod.GET))
                    .andExpect(header("X-Request-Id", "gateway-request-42"))
                    .andRespond(withSuccess(
                            "{\"accountNumber\":\"1234567890\",\"ownerId\":\"user-1\",\"status\":\"ACTIVE\"}",
                            MediaType.APPLICATION_JSON));

            assertEquals("user-1", client.getAccount("1234567890").ownerId());
            server.verify();
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    private static void assertServiceToken(String header) throws Exception {
        assertNotNull(header, "an Authorization header");
        assertTrue(header.startsWith("Bearer "), header);
        SignedJWT jwt = SignedJWT.parse(header.substring("Bearer ".length()));
        assertTrue(jwt.verify(new ECDSAVerifier(ServiceKeys.publicKeys(TestServiceKeys.PUBLIC_KEYS).get("payment-service"))), "signed with the key of payment-service");
        assertEquals("payment-service", jwt.getJWTClaimsSet().getSubject());
        assertEquals(List.of("account-service"), jwt.getJWTClaimsSet().getAudience());
        assertEquals("SERVICE", jwt.getJWTClaimsSet().getStringClaim("role"));
    }
}
