package org.elibanking.paymentservice.payout;

import org.elibanking.paymentservice.payout.PayoutProvider.Bank;
import org.elibanking.paymentservice.payout.PayoutProvider.Outcome;
import org.elibanking.paymentservice.payout.PayoutProvider.PayoutStatus;
import org.elibanking.paymentservice.payout.PayoutProvider.Resolution;
import org.elibanking.paymentservice.payout.PayoutProvider.SendResult;
import org.elibanking.paymentservice.payout.PayoutProvider.SendStatus;
import org.elibanking.paymentservice.payout.PayoutProvider.StatusResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The demo has simulated banks and the Monnify sandbox side by side. */
class DemoPayoutProviderTest {

    private static final BigDecimal AMOUNT = new BigDecimal("2000.00");

    private final PayoutProvider monnify = mock(PayoutProvider.class);
    private final PayoutProvider demo = new DemoPayoutProvider(monnify,
            new SimulatedPayoutProvider(SimulatedPayoutProvider.DefaultOutcome.SUCCESS, 0));

    @BeforeEach
    void sandbox() {
        when(monnify.getProviderName()).thenReturn("monnify");
        when(monnify.listBanks()).thenReturn(List.of(new Bank("GTBank", "058"), new Bank("Same code", "001")));
        when(monnify.resolveAccount("058", "0123456785")).thenReturn(new Resolution(Outcome.FOUND, "ELIJAH OBI PETER"));
    }

    @Test
    void showsTheSimulatedBanksFirstAndEachCodeOnce() {
        assertEquals(List.of("001", "002", "058"), demo.listBanks().stream().map(Bank::code).toList());
    }

    @Test
    void worksWithoutTheSandbox() {
        when(monnify.listBanks()).thenThrow(new IllegalStateException("down"));
        assertEquals(List.of("001", "002"), demo.listBanks().stream().map(Bank::code).toList());
    }

    @Test
    void showsTheWholeNameSoTheSenderCanCheckIt() {
        assertEquals("ELIJAH OBI PETER", demo.resolveAccount("058", "0123456785").accountName());
        assertEquals("SIMULATED ACCOUNT 6785", demo.resolveAccount("001", "0123456785").accountName());
    }

    @Test
    void aRealBankGoesToTheSandboxWithTheWholeName() {
        when(monnify.send("out-1", AMOUNT, "058", "0123456785", "ELIJAH OBI PETER", "Rent")).thenReturn(new SendResult("ref", SendStatus.ACCEPTED));

        assertEquals(new SendResult("ref", SendStatus.ACCEPTED, "monnify"),
                demo.send("out-1", AMOUNT, "058", "0123456785", "ELIJAH OBI PETER", "Rent"));
    }

    @Test
    void aPayoutThatWasSavedWithAPartOfTheNameStillGoesOut() {
        when(monnify.send("out-1", AMOUNT, "058", "0123456785", "ELIJAH OBI PETER", "Rent")).thenReturn(new SendResult("ref", SendStatus.ACCEPTED));

        assertEquals(SendStatus.ACCEPTED, demo.send("out-1", AMOUNT, "058", "0123456785", "ELIJAH O*** P***", "Rent").status());
    }

    @Test
    void aSimulatedBankNeverTouchesTheSandbox() {
        assertEquals("simulator", demo.send("out-1", AMOUNT, "001", "0123456785", "Ada Obi", "").providerName());
        assertEquals(PayoutStatus.SUCCESS, demo.checkStatus("out-1", "simulator").status());
        verify(monnify, never()).send(any(), any(), any(), any(), any(), any());
        verify(monnify, never()).getStatusDetails(any());
    }

    @Test
    void nothingIsSentWhenTheAccountIsGoneOrBelongsToAnotherPerson() {
        assertEquals(SendStatus.FAILED, demo.send("out-1", AMOUNT, "058", "0123456785", "SOMEBODY ELSE", "").status());
        when(monnify.resolveAccount("058", "0123456785")).thenReturn(new Resolution(Outcome.NOT_FOUND, null));
        assertEquals(SendStatus.FAILED, demo.send("out-1", AMOUNT, "058", "0123456785", "ELIJAH OBI PETER", "").status());
        when(monnify.resolveAccount("058", "0123456785")).thenReturn(new Resolution(Outcome.UNAVAILABLE, null));
        assertThrows(IllegalStateException.class, () -> demo.send("out-1", AMOUNT, "058", "0123456785", "ELIJAH OBI PETER", ""));
        verify(monnify, never()).send(any(), any(), any(), any(), any(), any());
    }

    @Test
    void asksTheProviderThatHasThePayout() {
        StatusResult paid = new StatusResult(PayoutStatus.SUCCESS, "out-7", AMOUNT, "NGN");
        when(monnify.getStatusDetails("out-7")).thenReturn(paid);

        assertEquals(paid, demo.checkStatus("out-7", "monnify"));
        assertEquals(paid, demo.checkStatus("out-7"));
    }
}
