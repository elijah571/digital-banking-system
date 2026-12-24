package org.elibanking.transactionservice.controller;

import lombok.RequiredArgsConstructor;
import org.elibanking.transactionservice.security.Caller;
import org.elibanking.transactionservice.service.RiskAlerts;
import org.elibanking.transactionservice.service.RiskAlerts.RiskAlertView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** For staff. SecurityConfig asks for risk.alerts.read to look, and risk.alerts.resolve to decide. */
@RestController
@RequestMapping("/api/v1/transactions")
@RequiredArgsConstructor
public class RiskAlertController {

    private final RiskAlerts alerts;

    @GetMapping("/risk-alerts")
    public List<RiskAlertView> list(@RequestParam(defaultValue = "false") boolean reviewed, @RequestParam(defaultValue = "50") int limit) {
        return alerts.list(reviewed, limit);
    }

    @PostMapping("/{transactionId}/risk-review")
    public RiskAlertView review(@PathVariable String transactionId, @RequestParam RiskAlerts.Outcome outcome, @RequestParam String note,
                                Caller caller) {
        return alerts.review(transactionId, outcome, note, caller.userId());
    }
}
