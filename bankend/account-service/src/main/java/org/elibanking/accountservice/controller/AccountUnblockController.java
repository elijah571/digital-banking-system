package org.elibanking.accountservice.controller;

import org.elibanking.accountservice.security.Caller;
import org.elibanking.accountservice.service.AccountBlocks;
import org.elibanking.accountservice.service.AccountBlocks.UnblockRequestView;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Opening a blocked account again, with two members of staff. SecurityConfig asks for the permission accounts.freeze. */
@RestController
@RequestMapping("/api/v1/accounts/unblock-requests")
public class AccountUnblockController {

    private final AccountBlocks blocks;

    public AccountUnblockController(AccountBlocks blocks) {
        this.blocks = blocks;
    }

    /** The answer is 202: the account opens when another member of staff approves. */
    @PostMapping
    public ResponseEntity<UnblockRequestView> request(@RequestParam String accountNumber, @RequestParam String reason, Caller caller) {
        return ResponseEntity.accepted().body(blocks.request(accountNumber, reason, caller));
    }

    @GetMapping
    public List<UnblockRequestView> list(@RequestParam(defaultValue = "PENDING") String status,
                                         @RequestParam(defaultValue = "50") int limit) {
        return blocks.list(status, limit);
    }

    @PostMapping("/{id}/approve")
    public UnblockRequestView approve(@PathVariable long id, Caller caller) {
        return blocks.approve(id, caller);
    }

    @PostMapping("/{id}/reject")
    public UnblockRequestView reject(@PathVariable long id, @RequestParam String reason, Caller caller) {
        return blocks.reject(id, reason, caller);
    }
}
