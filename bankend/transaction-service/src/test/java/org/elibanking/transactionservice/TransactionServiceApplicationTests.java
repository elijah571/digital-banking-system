package org.elibanking.transactionservice;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.elibanking.transactionservice.security.UserTokens;

@SpringBootTest(properties = {"transfer.pin-required=false", "internal-auth.private-key=" + TestServiceKeys.TRANSACTION,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS, "otp.hmac-key=transaction-service-test-otp-hmac-key-0123456789",
        "auth.jwt-secret=" + UserTokens.SECRET, "outbox.relay.enabled=false", "transfer.recovery.enabled=false"})
@Import(TestcontainersConfiguration.class)
class TransactionServiceApplicationTests {

    @Test
    void contextLoads() {
    }

}
