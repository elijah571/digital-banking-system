package org.elibanking.accountservice.service;

import org.elibanking.common.web.Mask;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.accountservice.dto.AccountResponse;
import org.elibanking.accountservice.dto.CreateAccountRequest;
import org.elibanking.accountservice.entity.Account;
import org.elibanking.accountservice.exception.AccountAccessDeniedException;
import org.elibanking.accountservice.exception.AccountAlreadyExistsException;
import org.elibanking.accountservice.exception.AccountNotFoundException;
import org.elibanking.accountservice.exception.AccountOperationException;
import org.elibanking.accountservice.exception.InvalidOpeningDepositException;
import org.elibanking.accountservice.ledger.LedgerPostingService;
import org.elibanking.accountservice.entity.AccountStatus;
import org.elibanking.accountservice.outbox.AccountActivityEvents;
import org.elibanking.accountservice.entity.AccountType;
import org.elibanking.accountservice.repository.AccountRepository;
import org.elibanking.accountservice.security.Caller;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class AccountService {

    private final AccountRepository accountRepository;
    private final AccountBlocks blocks;
    private final LedgerPostingService ledger;
    private final AccountActivityEvents activity;
    private static final SecureRandom secureRandom = new SecureRandom();

    private static final String PHONE_TAKEN = "An account with this phone number already exists. Use another number.";

    /** Opening deposits (wallet-plan 3.4, D4): on in dev, off in prod, where accounts open at 0 and are funded by a deposit. */
    @Value("${account.opening-deposit.enabled:false}")
    private boolean openingDepositEnabled;

    @Transactional
    public AccountResponse createAccount(CreateAccountRequest request, Caller caller) {
        // Logged-in users always open the account under their own (verified) email.
        String email = caller.isInternal() ? request.getEmail() : caller.email();
        if (email == null || email.isBlank()) {
            throw new AccountOperationException("Email is required");
        }
        log.info("Creating account for ownerId={}", caller.userId());
        if (accountRepository.existsByEmail(email)) {
            throw new AccountAlreadyExistsException("Account already exists for this email: " + email);
        }

        String phone = cleanPhone(request.getPhone());
        if (accountRepository.existsByPhone(phone)) {
            throw new AccountAlreadyExistsException(PHONE_TAKEN);
        }

        BigDecimal deposit = request.getInitialDeposit() == null ? BigDecimal.ZERO : request.getInitialDeposit();
        if (deposit.signum() < 0 || deposit.stripTrailingZeros().scale() > 2) {
            throw new InvalidOpeningDepositException("The opening deposit must be zero or positive, with at most 2 decimals");
        }
        if (deposit.signum() > 0 && !openingDepositEnabled) {
            throw new InvalidOpeningDepositException(
                    "An opening deposit is not accepted: accounts open at 0 and are funded by a deposit");
        }

        Account account = new Account();
        // The name of the person, not a nickname: everybody who sends money to this account sees it.
        account.setAccountHolderName(caller.fullName() == null ? request.getAccountHolderName() : caller.fullName());
        account.setAccountNumber(generateAccountNumber());
        account.setEmail(email);
        account.setOwnerId(caller.userId());
        account.setPhone(phone);
        account.setAccountType(request.getAccountType());
        account.setAccountStatus(AccountStatus.ACTIVE);
        account.setBalance(BigDecimal.ZERO);
        account.setDailyTransactionLimit(
                request.getAccountType() == AccountType.SAVINGS
                        ? new BigDecimal("100000")
                        : new BigDecimal("5000000")
        );

        // Flushed first, so the wallet can link to the row. The ledger sets the balance: the opening entry, if there is a
        // deposit, moves it into the wallet, and accounts.balance mirrors the wallet in the same transaction.
        Account savedAccount;
        try {
            savedAccount = accountRepository.saveAndFlush(account);
        } catch (DataIntegrityViolationException sameMoment) {   // two requests with one phone or email, at the same moment
            throw new AccountAlreadyExistsException("An account with this phone number or email already exists");
        }
        ledger.openAccount(savedAccount.getId(), "NGN", deposit);
        savedAccount.setBalance(deposit.setScale(2, RoundingMode.UNNECESSARY));
        activity.record("OPENED", savedAccount.getOwnerId(), savedAccount.getAccountNumber(), savedAccount.getBalance().toPlainString(), null);
        log.info("Account created: {}", Mask.account(savedAccount.getAccountNumber()));
        return mapToResponse(savedAccount);
    }

    /**
     * A phone number of any country, without spaces. A Nigerian number is saved in one way, so +234 803 456 7890 and 08034567890 are the
     * same person.
     */
    private static String cleanPhone(String typed) {
        String phone = typed == null ? "" : typed.replaceAll("[\\s().-]", "").replaceFirst("^00", "+").replaceFirst("^\\+?234(?=[789]\\d{9}$)", "0");
        if (!phone.matches("\\+?\\d{7,15}")) {
            throw new IllegalArgumentException("Enter a phone number of 7 to 15 digits, such as 08012345678 or +447911123456");
        }
        return phone;
    }

    public AccountResponse getAccount(String accountNumber, Caller caller) {
        return mapToResponse(findAccessible(accountNumber, caller));
    }

    public BigDecimal getBalance(String accountNumber, Caller caller) {
        return findAccessible(accountNumber, caller).getBalance();
    }

    /** Accounts owned by the logged-in user. Older accounts have a nickname such as "My savings", so they get the owner's name here. */
    @Transactional
    public List<AccountResponse> getMyAccounts(Caller caller) {
        List<Account> own = accountRepository.findAllByOwnerIdOrderByCreatedAtDesc(caller.userId());
        if (caller.fullName() != null && own.stream().anyMatch(account -> !caller.fullName().equals(account.getAccountHolderName()))) {
            // Only this column, so a balance that changes at the same moment is not overwritten.
            accountRepository.renameHolder(caller.userId(), caller.fullName());
            own = accountRepository.findAllByOwnerIdOrderByCreatedAtDesc(caller.userId());
        }
        return own.stream()
                .map(this::mapToResponse)
                .toList();
    }

    /** Hard cap on how many accounts one admin list page may return (Issue 15). */
    public static final int MAX_PAGE_SIZE = 200;
    /** Default page size when the admin does not pass {@code limit}. */
    public static final int DEFAULT_PAGE_SIZE = 50;

    /** One page of the admin list: the items plus the opaque cursor for the next page (null on the last page). */
    public record AccountPage(List<AccountResponse> items, String nextCursor) {}

    /**
     * Every account (ADMIN), kept as a no-arg delegate for existing callers/tests. Bounded: returns at most
     * {@link #DEFAULT_PAGE_SIZE} accounts, newest first. Issue 15: no longer loads the whole table.
     */
    public List<AccountResponse> getAllAccounts() {
        return getAllAccounts(null, DEFAULT_PAGE_SIZE).items();
    }

    /**
     * Admin list, keyset-paginated like {@code InternalAuditController}: newest first on {@code (createdAt, id)},
     * capped at {@link #MAX_PAGE_SIZE}. {@code cursor} is the opaque token returned as {@code nextCursor} from the
     * previous page; {@code null}/blank starts at the first page.
     */
    public AccountPage getAllAccounts(String cursor, int limit) {
        int size = Math.max(1, Math.min(limit, MAX_PAGE_SIZE));
        PageRequest page = PageRequest.of(0, size);
        List<Account> accounts;
        if (cursor == null || cursor.isBlank()) {
            accounts = accountRepository.findFirstPage(page);
        } else {
            Cursor c = Cursor.decode(cursor);
            accounts = accountRepository.findPageAfter(c.createdAt(), c.id(), page);
        }
        String next = accounts.size() < size ? null
                : Cursor.encode(accounts.getLast().getCreatedAt(), accounts.getLast().getId());
        return new AccountPage(accounts.stream().map(this::mapToResponse).toList(), next);
    }

    /** Opaque keyset cursor over {@code (createdAt, id)}, serialized as base64 of {@code createdAt|id}. */
    private record Cursor(LocalDateTime createdAt, String id) {
        static String encode(LocalDateTime createdAt, String id) {
            String raw = createdAt.toString() + '|' + id;
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String cursor) {
            try {
                String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
                int sep = raw.indexOf('|');
                if (sep < 0) {
                    throw new IllegalArgumentException("missing separator");
                }
                return new Cursor(LocalDateTime.parse(raw.substring(0, sep)), raw.substring(sep + 1));
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Invalid pagination cursor");
            }
        }
    }

    private Account findAccessible(String accountNumber, Caller caller) {
        Account account = accountRepository.findByAccountNumber(accountNumber)
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + accountNumber));
        if (!caller.canAccess(account.getOwnerId())) {
            throw new AccountAccessDeniedException("You do not have access to account " + accountNumber);
        }
        return account;
    }

    /** The fraud check blocks the account, through Kafka. */
    public void blockAccount(String accountNumber) {
        blockAccount(accountNumber, AccountBlocks.FRAUD_CHECK);
    }

    /** {@code actor} is who blocks it, for the audit log. */
    public void blockAccount(String accountNumber, String actor) {
        blocks.block(accountNumber, actor);
        log.info("Account blocked: {}", Mask.account(accountNumber));
    }

    /** Freezes every account of the caller and returns their numbers. */
    public List<String> freezeMyAccounts(Caller caller) {
        List<String> frozen = blocks.freezeOwn(caller.userId());
        log.info("A customer froze {} account(s)", frozen.size());
        return frozen;
    }

    private String generateAccountNumber() {
        String accountNumber;
        do {
            long number = 1_000_000_000L + secureRandom.nextLong(9_000_000_000L);
            accountNumber = String.format("%010d", number);
        } while (accountRepository.existsByAccountNumber(accountNumber));

        return accountNumber;
    }

    private AccountResponse mapToResponse(Account account) {
        AccountResponse response = new AccountResponse();
        response.setId(account.getId());
        response.setOwnerId(account.getOwnerId());
        response.setAccountHolderName(account.getAccountHolderName());
        response.setAccountNumber(account.getAccountNumber());
        response.setEmail(account.getEmail());
        response.setPhone(account.getPhone());
        response.setAccountType(account.getAccountType());
        response.setStatus(account.getAccountStatus());
        response.setAccountTier(account.getAccountTier());
        response.setBalance(account.getBalance());
        response.setDailyTransactionLimit(account.getDailyTransactionLimit());
        response.setCreatedAt(account.getCreatedAt());
        return response;
    }
}
