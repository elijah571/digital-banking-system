package org.elibanking.accountservice.ledger;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/** Internal: wallet-service reports that Stripe took the money of a card deposit back, or gave it back. */
@RestController
public class CardReversalController {

    private final CardReversals reversals;

    public CardReversalController(CardReversals reversals) {
        this.reversals = reversals;
    }

    @PostMapping("/internal/v1/ledger/card-reversals")
    public ResponseEntity<Void> reverse(@Valid @RequestBody CardReversalRequest request) {
        BigDecimal amount = new BigDecimal(request.amount());
        if (request.givenBack()) {
            reversals.giveBack(request.reference(), request.depositId(), request.accountNumber(), amount);
        } else {
            reversals.take(request.reference(), request.depositId(), request.accountNumber(), amount);
        }
        return ResponseEntity.noContent().build();
    }

    public record CardReversalRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_]{1,60}") String reference,
            @NotBlank String depositId,
            @NotBlank String accountNumber,
            @NotNull @Pattern(regexp = "\\d{1,12}\\.\\d{2}") String amount,
            @NotNull Boolean givenBack) {
    }
}
