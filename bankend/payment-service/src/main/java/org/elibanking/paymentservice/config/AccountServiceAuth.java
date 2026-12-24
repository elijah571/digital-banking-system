package org.elibanking.paymentservice.config;

import org.elibanking.common.security.ServiceTokens;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The service token payment-service sends to account-service, with {@code sub = payment-service} (wallet-plan 3.7). It is
 * signed with the private key of payment-service, which must be set; the context does not start without it.
 */
@Configuration
public class AccountServiceAuth {

    @Bean
    public ServiceTokens accountServiceTokens(@Value("${internal-auth.private-key:}") String privateKey,
                                              @Value("${internal-auth.subject}") String subject,
                                              @Value("${internal-auth.audience}") String audience) {
        return new ServiceTokens(privateKey, subject, audience);
    }
}
