package org.elibanking.walletservice.enquiry;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoOwnAccountTest {

    private static final String ACCOUNT = "001:0123456785";

    @Test
    void isOffByDefault() {
        DemoOwnAccount off = new DemoOwnAccount("", "simulator", new MockEnvironment());

        assertFalse(off.is("001", "0123456785"));
        assertFalse(off.is("", ""));
    }

    @Test
    void matchesOnlyTheOneAccount() {
        DemoOwnAccount demo = new DemoOwnAccount(ACCOUNT, "simulator", new MockEnvironment());

        assertTrue(demo.is("001", "0123456785"));
        assertFalse(demo.is("002", "0123456785"));
        assertFalse(demo.is("001", "0123456784"));
    }

    @Test
    void refusesToStartWithARealProviderOrInProduction() {
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");

        assertThrows(IllegalStateException.class, () -> new DemoOwnAccount(ACCOUNT, "flutterwave", new MockEnvironment()));
        assertThrows(IllegalStateException.class, () -> new DemoOwnAccount(ACCOUNT, "monnify", prod));
        assertDoesNotThrow(() -> new DemoOwnAccount(ACCOUNT, "monnify", new MockEnvironment()));   // the sandbox
        assertThrows(IllegalStateException.class, () -> new DemoOwnAccount(ACCOUNT, "simulator", prod));
        assertDoesNotThrow(() -> new DemoOwnAccount("", "flutterwave", prod));
    }
}
