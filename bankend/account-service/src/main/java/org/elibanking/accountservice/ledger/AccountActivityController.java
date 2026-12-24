package org.elibanking.accountservice.ledger;

import org.elibanking.accountservice.security.Caller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own money in and out. The owner comes from the login, so nobody can ask for another customer. */
@RestController
@RequestMapping("/api/v1/accounts/me")
public class AccountActivityController {

    private final AccountActivity activity;

    public AccountActivityController(AccountActivity activity) {
        this.activity = activity;
    }

    @GetMapping("/activity")
    public AccountActivity.View activity(Caller caller) {
        return activity.of(caller.userId());
    }
}
