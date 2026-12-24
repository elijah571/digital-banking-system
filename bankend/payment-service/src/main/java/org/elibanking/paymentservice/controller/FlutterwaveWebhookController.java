package org.elibanking.paymentservice.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.elibanking.paymentservice.payout.FlutterwaveWebhookService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Public Flutterwave webhook endpoint. It acknowledges only after the event is durably recorded in the payment_outbox (wallet-plan 9.6). */
@RestController
@RequestMapping("/webhooks/flutterwave")
public class FlutterwaveWebhookController {

    /** The same limit as in the gateway route. A real event is about 1 KB. */
    static final int MAX_BYTES = 256 * 1024;

    private final FlutterwaveWebhookService webhooks;

    public FlutterwaveWebhookController(FlutterwaveWebhookService webhooks) {
        this.webhooks = webhooks;
    }

    /** The secret is checked before the body is read, so a stranger cannot fill the memory with a big body. */
    @PostMapping
    public ResponseEntity<Void> receive(HttpServletRequest request,
                                        @RequestHeader(name = "verif-hash", required = false) String verifHash) throws IOException {
        webhooks.verifySignature(verifHash);
        byte[] body = request.getInputStream().readNBytes(MAX_BYTES + 1);
        if (body.length > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "Webhook body is too large");
        }
        webhooks.record(new String(body, StandardCharsets.UTF_8));
        return ResponseEntity.ok().build();
    }
}
