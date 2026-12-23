package org.elibanking.accountservice.ledger;

import org.elibanking.accountservice.ledger.AdminAdjustments.AdjustmentView;
import org.elibanking.accountservice.security.Caller;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * ADMIN only (the security chain checks {@code /api/v1/admin/**}). Reconciliation, and the admin credit and deduct, which need
 * a second admin (wallet-plan 3.2, 3.4, D5, ADM-1). Amounts are strings.
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminLedgerController {

    public record ReconciliationView(boolean clean, List<String> issues) {
    }

    private final ReconciliationService reconciliation;
    private final AdminAdjustments adjustments;

    public AdminLedgerController(ReconciliationService reconciliation, AdminAdjustments adjustments) {
        this.reconciliation = reconciliation;
        this.adjustments = adjustments;
    }

    @GetMapping("/ledger/reconciliation")
    public ReconciliationView reconciliation() {
        ReconciliationReport report = reconciliation.check();
        return new ReconciliationView(report.clean(), report.issues());
    }

    /** Asks for a credit. The answer is 202: the money moves when another admin approves the request. */
    @PutMapping("/accounts/{accountNumber}/credit")
    public ResponseEntity<AdjustmentView> credit(@PathVariable String accountNumber, @RequestParam String amount,
                                                 @RequestParam String reason,
                                                 @RequestHeader("Idempotency-Key") String idempotencyKey, Caller caller) {
        return ResponseEntity.accepted().body(adjustments.request(accountNumber, AdminAdjustments.Direction.CREDIT, amount, reason,
                idempotencyKey, caller.userId()));
    }

    /** Asks for a deduct, with the same rules as a credit. */
    @PutMapping("/accounts/{accountNumber}/deduct")
    public ResponseEntity<AdjustmentView> deduct(@PathVariable String accountNumber, @RequestParam String amount,
                                                 @RequestParam String reason,
                                                 @RequestHeader("Idempotency-Key") String idempotencyKey, Caller caller) {
        return ResponseEntity.accepted().body(adjustments.request(accountNumber, AdminAdjustments.Direction.DEDUCT, amount, reason,
                idempotencyKey, caller.userId()));
    }

    @GetMapping("/adjustments")
    public List<AdjustmentView> adjustments(@RequestParam(defaultValue = "PENDING") String status,
                                            @RequestParam(defaultValue = "50") int limit) {
        return adjustments.list(status, limit);
    }

    @PostMapping("/adjustments/{id}/approve")
    public AdjustmentView approve(@PathVariable long id, Caller caller) {
        return adjustments.approve(id, caller.userId());
    }

    @PostMapping("/adjustments/{id}/reject")
    public AdjustmentView reject(@PathVariable long id, @RequestParam String reason, Caller caller) {
        return adjustments.reject(id, reason, caller.userId());
    }
}
