package org.elibanking.walletservice.beneficiary;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.elibanking.walletservice.enquiry.BankListService;
import org.elibanking.walletservice.enquiry.NameEnquiryService;
import org.elibanking.walletservice.exception.RequestRefusedException;
import org.elibanking.walletservice.security.Caller;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/** The people a customer pays often. Everybody sees and changes only their own list. */
@RestController
@RequestMapping("/api/v1/transfers/beneficiaries")
public class BeneficiaryController {

    static final int MOST = 50;
    private static final int LONGEST_NAME = 120;

    /** No name here: the bank says who has the account. {@code nameEnquiryRef} is the check that the customer already saw, if there was one. */
    public record NewBeneficiary(@NotBlank @Size(max = 20) String bankCode,
                                 @NotBlank @Pattern(regexp = "^\\d{10}$", message = "accountNumber must be 10 digits") String accountNumber,
                                 @Size(max = 64) String nameEnquiryRef) {
    }

    /** {@code own} is true for an account at our own bank. */
    public record Beneficiary(long id, String name, String bankCode, String bankName, boolean own, String accountNumber, String createdAt) {
    }

    private final JdbcTemplate jdbc;
    private final BankListService banks;
    private final NameEnquiryService enquiries;
    private final String ownBankCode;

    public BeneficiaryController(JdbcTemplate jdbc, BankListService banks, NameEnquiryService enquiries,
                                 @Value("${wallet.own-bank.code}") String ownBankCode) {
        this.jdbc = jdbc;
        this.banks = banks;
        this.enquiries = enquiries;
        this.ownBankCode = ownBankCode;
    }

    @GetMapping
    public List<Beneficiary> list(Caller caller) {
        return jdbc.query("SELECT id, name, bank_code, bank_name, account_number, created_at FROM beneficiary WHERE user_id = ? ORDER BY name, id",
                (rs, n) -> new Beneficiary(rs.getLong("id"), rs.getString("name"), rs.getString("bank_code"), rs.getString("bank_name"),
                        ownBankCode.equals(rs.getString("bank_code")), rs.getString("account_number"),
                        rs.getObject("created_at", LocalDateTime.class) + "Z"), caller.userId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public List<Beneficiary> add(@Valid @RequestBody NewBeneficiary body, Caller caller) {
        String bankName = banks.list().stream().filter(bank -> bank.code().equals(body.bankCode())).map(bank -> bank.name()).findFirst()
                .orElseThrow(() -> new RequestRefusedException(HttpStatus.BAD_REQUEST, "Choose a bank from the list"));
        Integer saved = jdbc.queryForObject("SELECT COUNT(*) FROM beneficiary WHERE user_id = ?", Integer.class, caller.userId());
        if (saved != null && saved >= MOST) {
            throw new RequestRefusedException(HttpStatus.CONFLICT, "You can save at most " + MOST + " beneficiaries. Remove one first.");
        }
        Integer same = jdbc.queryForObject("SELECT COUNT(*) FROM beneficiary WHERE user_id = ? AND bank_code = ? AND account_number = ?",
                Integer.class, caller.userId(), body.bankCode(), body.accountNumber());
        if (same != null && same > 0) throw alreadySaved();
        try {
            jdbc.update("INSERT INTO beneficiary (user_id, name, bank_code, bank_name, account_number) VALUES (?, ?, ?, ?, ?)",
                    caller.userId(), holder(body, caller), body.bankCode(), bankName, body.accountNumber());
        } catch (DuplicateKeyException already) {
            throw alreadySaved();
        }
        return list(caller);
    }

    private String holder(NewBeneficiary body, Caller caller) {
        String name = body.nameEnquiryRef() == null || body.nameEnquiryRef().isBlank()
                ? enquiries.enquire(caller.userId(), caller.fullName(), body.bankCode(), body.accountNumber()).accountName()
                : enquiries.validate(caller.userId(), body.nameEnquiryRef(), body.bankCode(), body.accountNumber()).getAccountName();
        return name.length() > LONGEST_NAME ? name.substring(0, LONGEST_NAME) : name;
    }

    private static RequestRefusedException alreadySaved() {
        return new RequestRefusedException(HttpStatus.CONFLICT, "This bank account is already saved as a beneficiary");
    }

    /** Removing somebody else's, or one that is gone, changes nothing and says the same. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable long id, Caller caller) {
        jdbc.update("DELETE FROM beneficiary WHERE id = ? AND user_id = ?", id, caller.userId());
    }
}
