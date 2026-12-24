package org.elibanking.frauddetectionservice.config;

import org.elibanking.common.security.ServiceTokenDecoder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/** Checks the service tokens that the internal API accepts (wallet-plan 3.7). A user token never validates here. */
@Configuration
class InternalTokenConfig {

    @Bean
    JwtDecoder internalTokenDecoder(@Value("${internal-auth.public-keys:}") String publicKeys,
                                    @Value("${internal-auth.inbound-audience}") String audience) {
        return ServiceTokenDecoder.create(publicKeys, audience);
    }
}
