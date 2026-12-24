package org.elibanking.transactionservice.config;

import org.elibanking.common.security.ServiceKeys;
import org.elibanking.common.testsupport.TestServiceKeys;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.elibanking.common.security.ServiceTokens;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountServiceAuthTest {

    @Test
    void everyCallToAccountServiceCarriesAServiceTokenNamingTransactionService() throws Exception {
        ServiceTokens tokens = new ServiceTokens(TestServiceKeys.TRANSACTION, "transaction-service", "account-service");
        RequestInterceptor interceptor = new AccountServiceAuth().accountServiceTokenInterceptor(tokens);

        RequestTemplate template = new RequestTemplate();
        interceptor.apply(template);

        Collection<String> values = template.headers().get("Authorization");
        assertNotNull(values, "the Feign request has an Authorization header");
        assertEquals(1, values.size());
        String header = values.iterator().next();
        assertTrue(header.startsWith("Bearer "), header);

        SignedJWT jwt = SignedJWT.parse(header.substring("Bearer ".length()));
        assertTrue(jwt.verify(new ECDSAVerifier(ServiceKeys.publicKeys(TestServiceKeys.PUBLIC_KEYS).get("transaction-service"))));
        assertEquals("transaction-service", jwt.getJWTClaimsSet().getSubject());
        assertEquals(List.of("account-service"), jwt.getJWTClaimsSet().getAudience());
        assertEquals("SERVICE", jwt.getJWTClaimsSet().getStringClaim("role"));
    }

    @Test
    void forwardsTheCurrentRequestIdToAccountService() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Request-Id", "gateway-request-42");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            RequestTemplate template = new RequestTemplate();
            new AccountServiceAuth().accountServiceTokenInterceptor(
                    new ServiceTokens(TestServiceKeys.TRANSACTION, "transaction-service", "account-service")).apply(template);

            assertEquals(List.of("gateway-request-42"), template.headers().get("X-Request-Id"));
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }
}
