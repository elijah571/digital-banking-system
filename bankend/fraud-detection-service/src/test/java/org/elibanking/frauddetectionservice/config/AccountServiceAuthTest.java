package org.elibanking.frauddetectionservice.config;

import org.elibanking.common.security.ServiceKeys;
import org.elibanking.common.testsupport.TestServiceKeys;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.elibanking.common.security.ServiceTokens;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountServiceAuthTest {

    @Test
    void everyCallToAccountServiceCarriesAServiceTokenNamingFraudDetection() throws Exception {
        ServiceTokens tokens = new ServiceTokens(TestServiceKeys.FRAUD, "fraud-detection-service", "account-service");
        RequestInterceptor interceptor = new AccountServiceAuth().accountServiceTokenInterceptor(tokens);

        RequestTemplate template = new RequestTemplate();
        interceptor.apply(template);

        Collection<String> values = template.headers().get("Authorization");
        assertNotNull(values, "the Feign request has an Authorization header");
        assertEquals(1, values.size());
        String header = values.iterator().next();
        assertTrue(header.startsWith("Bearer "), header);

        SignedJWT jwt = SignedJWT.parse(header.substring("Bearer ".length()));
        assertTrue(jwt.verify(new ECDSAVerifier(ServiceKeys.publicKeys(TestServiceKeys.PUBLIC_KEYS).get("fraud-detection-service"))));
        assertEquals("fraud-detection-service", jwt.getJWTClaimsSet().getSubject());
        assertEquals(List.of("account-service"), jwt.getJWTClaimsSet().getAudience());
        assertEquals("SERVICE", jwt.getJWTClaimsSet().getStringClaim("role"));
    }
}
