package org.elibanking.paymentservice.payout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProviderRefusalTest {

    @Test
    void readsTheReasonOfBothProviders() {
        assertEquals("merchant is not enabled to make transfers.", ProviderRefusal.reason(
                "{\"status\":\"error\",\"message\":\"merchant is not enabled to make transfers.\",\"data\":null}"));
        assertEquals("Insufficient balance", ProviderRefusal.reason(
                "{\"requestSuccessful\":false,\"responseMessage\":\"Insufficient balance\",\"responseCode\":\"D04\"}"));
    }

    @Test
    void hidesAccountNumbersAndSurvivesOtherAnswers() {
        assertEquals("Account ****** is invalid", ProviderRefusal.reason("{\"message\":\"Account 0123456789 is invalid\"}"));
        assertEquals("no reason given", ProviderRefusal.reason("<html>403</html>"));
        assertEquals("no reason given", ProviderRefusal.reason(null));
        assertEquals(200, ProviderRefusal.reason("{\"message\":\"" + "x".repeat(900) + "\"}").length());
    }
}
