package org.elibanking.frauddetectionservice;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest(properties = {"internal-auth.private-key=" + TestServiceKeys.FRAUD,
        "internal-auth.public-keys=" + TestServiceKeys.PUBLIC_KEYS})
@Import(TestcontainersConfiguration.class)
class FraudDetectionServiceApplicationTests {

    @Test
    void contextLoads() {
    }

}
