package org.elibanking.notificationservice;

import org.elibanking.common.testsupport.TestServiceKeys;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest(properties = {
        "spring.mail.username=",
        "spring.mail.password=",
        "internal-auth.private-key=" + TestServiceKeys.NOTIFICATION,
        "auth.public-key=" + TestServiceKeys.LOGIN_PUBLIC
})
@Import(TestcontainersConfiguration.class)
class NotificationServiceApplicationTests {

    @Test
    void contextLoads() {
    }

}
