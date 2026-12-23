package org.elibanking.apigateway;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest(properties = {
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC
})
@Import(TestcontainersConfiguration.class)
class ApiGatewayApplicationTests {

    @Test
    void contextLoads() {
    }

}
