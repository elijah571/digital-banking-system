package org.elibanking.paymentservice.controller;

import org.elibanking.paymentservice.payout.FlutterwaveWebhookService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FlutterwaveWebhookControllerTest {

    private final FlutterwaveWebhookService webhooks = mock(FlutterwaveWebhookService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new FlutterwaveWebhookController(webhooks)).build();

    @Test
    void aSignedEventIsRecordedAsItWasSent() throws Exception {
        String event = "{\"event\":\"transfer.completed\", \"data\":{\"narration\":\"\u20A6500 for Ad\u00E9\"}}";
        mvc.perform(post("/webhooks/flutterwave").header("verif-hash", "good").content(event)).andExpect(status().isOk());
        verify(webhooks).verifySignature("good");
        verify(webhooks).record(event);
    }

    @Test
    void aWrongSecretOrABodyThatIsTooLargeIsNotRecorded() throws Exception {
        byte[] large = new byte[FlutterwaveWebhookController.MAX_BYTES + 1];
        mvc.perform(post("/webhooks/flutterwave").header("verif-hash", "good").content(large)).andExpect(status().isContentTooLarge());
        doThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST)).when(webhooks).verifySignature("wrong");
        mvc.perform(post("/webhooks/flutterwave").header("verif-hash", "wrong").content(large)).andExpect(status().isBadRequest());
        verify(webhooks, never()).record(any());
    }
}
