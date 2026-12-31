package org.elibanking.apigateway.config;

import io.netty.channel.ChannelOption;
import org.junit.jupiter.api.Test;
import reactor.netty.http.client.HttpClient;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The gateway gives up quickly on a service that is gone. How long an address is kept was tested with a container that moved. */
class ServiceAddressesTest {

    @Test
    void aServiceThatIsGoneIsGivenUpQuickly() {
        HttpClient client = new ServiceAddresses().freshServiceAddresses().customize(HttpClient.create());
        assertEquals(ServiceAddresses.CONNECT_TIMEOUT_MS, client.configuration().options().get(ChannelOption.CONNECT_TIMEOUT_MILLIS));
    }
}
