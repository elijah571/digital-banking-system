package org.elibanking.accountservice.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.accountservice.dto.AccountResponse;
import org.elibanking.accountservice.dto.CreateAccountRequest;
import org.elibanking.accountservice.dto.MoneyJson;
import org.elibanking.accountservice.entity.AccountStatus;
import org.elibanking.accountservice.security.Caller;
import org.elibanking.accountservice.service.AccountSearch;
import org.elibanking.accountservice.service.AccountService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.StringNode;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/v1/accounts")
@Slf4j
@RequiredArgsConstructor
@Tag(name = "Accounts", description = "Open accounts, read balances, and the balance operations used by the transfer saga")
public class AccountController {

    private final AccountService accountService;
    private final AccountSearch search;

    @PostMapping("/create")
    @Operation(summary = "Open a new account",
            description = "Creates an ACTIVE account owned by the logged-in user, with a generated 10-digit account number. "
                    + "The account email is the user's login email. The initial deposit becomes the opening balance. "
                    + "Daily limit: SAVINGS 100,000 · CURRENT 5,000,000.")
    @ApiResponse(responseCode = "201", description = "Account created")
    @ApiResponse(responseCode = "400", description = "Validation failed (missing name, invalid email, non-positive deposit…)",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "An account already exists for this email",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<AccountResponse> createAccount(
            @Valid @RequestBody CreateAccountRequest request, Caller caller
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(accountService.createAccount(request, caller));
    }

    @GetMapping("/me")
    @Operation(summary = "My accounts", description = "Accounts owned by the logged-in user.")
    @ApiResponse(responseCode = "200", description = "List of accounts (may be empty)")
    public List<AccountResponse> getMyAccounts(Caller caller) {
        return accountService.getMyAccounts(caller);
    }

    public record FreezeResponse(List<String> frozenAccounts) {
    }

    @PostMapping("/me/freeze")
    @Operation(summary = "Freeze my accounts", description = "Blocks every account of the logged-in user at once. A repeat changes nothing. "
            + "The customer cannot undo it: one member of staff asks to unblock, and another one approves.")
    @ApiResponse(responseCode = "200", description = "The accounts are blocked")
    @ApiResponse(responseCode = "404", description = "The user has no account",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public FreezeResponse freezeMyAccounts(Caller caller) {
        return new FreezeResponse(accountService.freezeMyAccounts(caller));
    }

    @GetMapping
    @Operation(summary = "List all accounts (ADMIN)",
            description = "Accounts in the bank, newest first. Keyset-paginated (Issue 15): pass `limit` (default 50, "
                    + "max 200) and the opaque `cursor` returned in the `X-Next-Cursor` response header to fetch the next "
                    + "page. The response body stays a plain JSON array for backward compatibility. With `page` (from 0) this is a search "
                    + "instead: `q` looks in the name, account number, email and phone, and the `X-Total-Count` header has the number of matches.")
    @ApiResponse(responseCode = "200", description = "A page of accounts; `X-Next-Cursor` header carries the next cursor (absent on the last page)")
    @ApiResponse(responseCode = "400", description = "Invalid pagination cursor",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Not an admin")
    public ResponseEntity<List<AccountResponse>> getAllAccounts(
            @Parameter(description = "Max accounts per page (default 50, hard max 200)")
            @RequestParam(defaultValue = "50") int limit,
            @Parameter(description = "Opaque keyset cursor from a previous page's X-Next-Cursor header")
            @RequestParam(required = false) String cursor,
            @Parameter(description = "Page number from 0. Turns on the search")
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) String q,
            @Parameter(description = "Also search in emails and phone numbers")
            @RequestParam(defaultValue = "true") boolean contacts,
            @RequestParam(required = false) AccountStatus status,
            @Parameter(description = "Only the accounts of these users")
            @RequestParam(required = false) List<String> ownerId,
            @RequestParam(defaultValue = "NEWEST") AccountSearch.Order sort
    ) {
        if (page != null) {
            var found = search.find(new AccountSearch.Wanted(q, contacts, status, ownerId), sort, page, limit).map(accountService::mapToResponse);
            return ResponseEntity.ok().header("X-Total-Count", String.valueOf(found.getTotalElements())).body(found.getContent());
        }
        AccountService.AccountPage newest = accountService.getAllAccounts(cursor, limit);
        ResponseEntity.BodyBuilder response = ResponseEntity.ok();
        if (newest.nextCursor() != null) {
            response.header("X-Next-Cursor", newest.nextCursor());
        }
        return response.body(newest.items());
    }

    @GetMapping("/{accountNumber}")
    @Operation(summary = "Get account details", description = "Users can only read their own accounts; admins can read any.")
    @ApiResponse(responseCode = "200", description = "Account found")
    @ApiResponse(responseCode = "403", description = "Account belongs to another user",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "Account not found",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<AccountResponse> getAccount(
            @Parameter(description = "10-digit account number", example = "3693612260") @PathVariable String accountNumber,
            Caller caller
    ) {
        return ResponseEntity.ok(accountService.getAccount(accountNumber, caller));
    }

    @GetMapping("/{accountNumber}/balance")
    @Operation(summary = "Get account balance",
            description = "Returns the current balance as a JSON string with two decimal places, e.g. `\"9000.00\"` (wallet-plan D3).")
    @ApiResponse(responseCode = "200", description = "Current balance, as a string")
    @ApiResponse(responseCode = "403", description = "Account belongs to another user",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "Account not found",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<JsonNode> getBalance(
            @Parameter(description = "10-digit account number", example = "3693612260") @PathVariable String accountNumber,
            Caller caller
    ) {
        // A bare JSON string: a String body would be written unquoted, as a number.
        BigDecimal balance = accountService.getBalance(accountNumber, caller);
        return ResponseEntity.ok(StringNode.valueOf(MoneyJson.plain(balance)));
    }

    @PutMapping("/{accountNumber}/block")
    @Operation(summary = "Block an account (ADMIN)",
            description = "Sets the account status to BLOCKED. A blocked account can no longer send money. "
                    + "Also triggered automatically when a wrong OTP is entered.")
    @ApiResponse(responseCode = "200", description = "Account blocked")
    @ApiResponse(responseCode = "404", description = "Account not found",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<String> blockAccount(
            @Parameter(description = "10-digit account number", example = "3693612260") @PathVariable String accountNumber,
            Caller caller
    ) {
        accountService.blockAccount(accountNumber, caller.userId());
        return ResponseEntity.ok("Account blocked successfully");
    }
}
