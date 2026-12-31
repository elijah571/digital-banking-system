package org.elibanking.apigateway.config;

import io.netty.channel.ChannelOption;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * An update gives a restarted service a new address. Docker says that an address is good for ten minutes, and the gateway believed that,
 * so it called the old address and answered 500 until the time was over. Now it asks again after a few seconds, and a service that does
 * not answer the call is given up on quickly.
 */
@Configuration
public class ServiceAddresses {

    static final Duration REMEMBERED = Duration.ofSeconds(2);
    static final int CONNECT_TIMEOUT_MS = 3000;

    @Bean
    HttpClientCustomizer freshServiceAddresses() {
        return client -> client
                .resolver(names -> names.cacheMaxTimeToLive(REMEMBERED).cacheNegativeTimeToLive(Duration.ZERO))
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, CONNECT_TIMEOUT_MS);
    }
}
