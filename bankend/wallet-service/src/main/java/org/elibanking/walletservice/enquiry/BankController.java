package org.elibanking.walletservice.enquiry;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The banks a transfer can go to (wallet-plan 8.4). A user token is required for every /api route. */
@RestController
@RequestMapping("/api/v1/banks")
public class BankController {

    /** @param own true for this bank, so the web app can check the name of another customer of ours */
    public record BankView(String name, String code, boolean own) {
    }

    private final BankListService banks;
    private final String ownBankCode;

    public BankController(BankListService banks, @Value("${wallet.own-bank.code}") String ownBankCode) {
        this.banks = banks;
        this.ownBankCode = ownBankCode;
    }

    @GetMapping
    public List<BankView> list() {
        return banks.list().stream().map(bank -> new BankView(bank.name(), bank.code(), ownBankCode.equals(bank.code()))).toList();
    }
}
