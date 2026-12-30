package org.elibanking.transactionservice.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.transactionservice.dto.PaymentAttempt;
import org.elibanking.transactionservice.dto.TransactionRequest;
import org.elibanking.transactionservice.dto.TransactionResponse;
import org.elibanking.transactionservice.entity.TransactionStatus;
import org.elibanking.transactionservice.exception.TransactionAccessDeniedException;
import org.elibanking.transactionservice.security.Caller;
import org.elibanking.transactionservice.service.IdempotentTransfers;
import org.elibanking.transactionservice.service.TransactionSearch;
import org.elibanking.transactionservice.service.TransactionalService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/v1/transactions")
@Slf4j
@RequiredArgsConstructor
@Tag(name = "Transactions", description = "Money transfers (saga with fraud check) and OTP verification")
public class TransactionController {

    private final TransactionalService transactionalService;
    private final TransactionSearch search;
    private final IdempotentTransfers idempotentTransfers;
    private final ObjectMapper json;

    @PostMapping
    @Operation(summary = "Transfer money",
            description = """
                    Sends money **from one of your own accounts**. Debits the sender immediately and returns the transaction with status **PROCESSING**.
                    If `bankCode` is another bank's code, include a recent `nameEnquiryRef` from `POST /api/v1/transfers/name-enquiry`; the request opens an external payout through wallet-service and returns **202** with its payout status. An omitted or own-bank `bankCode` keeps the internal transfer flow, and a name-enquiry reference is optional there.
                    The fraud-detection service then checks it asynchronously (usually < 1 s):

                    * **clean** → status becomes **COMPLETED** and the receiver is credited
                    * **suspicious** (> 5 transfers/min, amount > 5× the account's average, or > 90 % of balance)
                      → status becomes **PENDING_VERIFICATION** and an OTP is sent (valid 5 minutes).
                      Confirm with `POST /api/v1/transactions/{id}/verify`.

                    Poll `GET /api/v1/transactions/{id}` to follow the status.""")
    @ApiResponse(responseCode = "201", description = "Transfer accepted, status PROCESSING")
    @ApiResponse(responseCode = "202", description = "External bank payout accepted; poll /api/v1/wallet/payouts/{id}")
    @ApiResponse(responseCode = "400", description = "Validation failed (missing account numbers, non-positive amount, missing type)",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Sender account is not yours",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "Sender account not found",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "The same Idempotency-Key is still being processed; retry later",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "422", description = "Insufficient funds, sender account not active, or the Idempotency-Key was used for a different request",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "502", description = "Account service unavailable",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<?> transfer(
            @Parameter(description = "Unique per transfer. A repeat with the same key and body returns the first result and moves no money.",
                    required = true)
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody TransactionRequest request, Caller caller
    ) {
        if (idempotentTransfers.isExternalBank(request.getBankCode())) {
            IdempotentTransfers.ExternalReply reply = idempotentTransfers.externalTransfer(idempotencyKey, request, caller);
            return ResponseEntity.status(reply.status()).contentType(MediaType.APPLICATION_JSON).body(json.readTree(reply.body()));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(idempotentTransfers.transfer(idempotencyKey, request, caller));
    }

    @PostMapping("/attempts/settle")
    @Operation(summary = "What happened to my transfer?",
            description = """
                    For a client that sent a transfer and never got the answer, also after it was closed and opened again.

                    * **ACCEPTED** → follow `transactionId`, or `payoutId` for another bank
                    * **REFUSED** → no money moved, see `reason`
                    * **PROCESSING** → ask again in a few seconds
                    * **NEVER_RECEIVED** → no money moved, and this key is now closed. If the first request still arrives, it is refused.""")
    @ApiResponse(responseCode = "200", description = "The state of the attempt")
    public PaymentAttempt settle(
            @Parameter(description = "The key of the transfer you ask about", required = true)
            @RequestHeader("Idempotency-Key") String idempotencyKey, Caller caller) {
        return idempotentTransfers.settle(idempotencyKey, caller);
    }

    @GetMapping("/{transactionId}")
    @Operation(summary = "Get a transaction",
            description = "Status is one of PROCESSING, PENDING_VERIFICATION, COMPLETED, FLAGGED.")
    @ApiResponse(responseCode = "200", description = "Transaction found")
    @ApiResponse(responseCode = "403", description = "Transaction belongs to another user",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "Transaction not found",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<TransactionResponse> getTransaction(
            @Parameter(description = "Transaction id (UUID)", example = "3698340e-3947-4615-a4fd-fd903a1a436e")
            @PathVariable String transactionId, Caller caller
    ) {
        return ResponseEntity.ok(transactionalService.getTransaction(transactionId, caller));
    }

    @GetMapping
    @Operation(summary = "List all transactions (ADMIN)",
            description = "Transactions, newest first. Keyset-paginated (Issue 15): pass `limit` (default 50, max 200) "
                    + "and the opaque `cursor` returned in the `X-Next-Cursor` response header to fetch the next page. "
                    + "The response body stays a plain JSON array for backward compatibility. With `page` (from 0) this is a search instead: "
                    + "`q` looks in the reference, the account numbers and the description, and the `X-Total-Count` header has the number of matches.")
    @ApiResponse(responseCode = "200", description = "A page of transactions; `X-Next-Cursor` header carries the next cursor (absent on the last page)")
    @ApiResponse(responseCode = "400", description = "Invalid pagination cursor",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Not an admin")
    public ResponseEntity<List<TransactionResponse>> getAllTransactions(
            @Parameter(description = "Max transactions per page (default 50, hard max 200)")
            @RequestParam(defaultValue = "50") int limit,
            @Parameter(description = "Opaque keyset cursor from a previous page's X-Next-Cursor header")
            @RequestParam(required = false) String cursor,
            @Parameter(description = "Page number from 0. Turns on the search")
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<TransactionStatus> status,
            @RequestParam(defaultValue = "NEWEST") TransactionSearch.Order sort,
            Caller caller) {
        if (!caller.hasPermission(org.elibanking.common.security.AdminRbac.TRANSACTIONS_READ)) {
            throw new TransactionAccessDeniedException("Transaction read permission required");
        }
        if (page != null) {
            var found = search.find(q, status, sort, page, limit).map(transactionalService::mapToResponse);
            return ResponseEntity.ok().header("X-Total-Count", String.valueOf(found.getTotalElements())).body(found.getContent());
        }
        TransactionalService.TransactionPage newest = transactionalService.getAllTransactions(cursor, limit);
        ResponseEntity.BodyBuilder response = ResponseEntity.ok();
        if (newest.nextCursor() != null) {
            response.header("X-Next-Cursor", newest.nextCursor());
        }
        return response.body(newest.items());
    }

    @GetMapping("/account/{accountNumber}")
    @Operation(summary = "Transaction history of an account",
            description = "Transfers sent by this account, and completed transfers it **received**, newest first. Empty list if there are none.")
    @ApiResponse(responseCode = "200", description = "List of transactions (may be empty)")
    @ApiResponse(responseCode = "403", description = "Account belongs to another user",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<List<TransactionResponse>> getTransactionHistory(
            @Parameter(description = "10-digit account number", example = "3693612260") @PathVariable String accountNumber,
            Caller caller
    ) {
        return ResponseEntity.ok(transactionalService.getTransactionHistory(accountNumber, caller));
    }

    @PostMapping("/{transactionId}/verify")
    @Operation(summary = "Verify OTP for a flagged transfer",
            description = """
                    Only for transactions in **PENDING_VERIFICATION**.

                    * correct OTP → **COMPLETED**, receiver credited
                    * wrong OTP, first or second attempt → **400** (`Incorrect OTP. N attempts left`), still PENDING_VERIFICATION
                    * wrong OTP, third attempt → **FLAGGED**, sender refunded and sender account **BLOCKED**
                    * OTP expired (5 min) → **EXPIRED**, sender refunded. A transfer whose code is never sent is also **EXPIRED** by the recovery job, once it is older than the code's lifetime plus five minutes.

                    The OTP is delivered by notification-service (currently written to its log).""")
    @ApiResponse(responseCode = "200", description = "Verification processed — check `status` in the body")
    @ApiResponse(responseCode = "400", description = "Wrong OTP, with attempts left (the transfer stays PENDING_VERIFICATION)",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "Transaction not found",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Only the sender can verify",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "Transaction is not awaiting OTP verification (e.g. already verified)",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<TransactionResponse> verifyOTP(
            @Parameter(description = "Transaction id (UUID)") @PathVariable String transactionId,
            @RequestBody(required = false) TransferCode code,
            @Parameter(description = "Old way, because an address can be in a log. Send {\"otp\": \"403826\"} in the body.", deprecated = true) @RequestParam(required = false) String otp,
            Caller caller
    ) {
        return ResponseEntity.ok(
                transactionalService.verifyOTP(transactionId, code == null ? otp : code.otp(), caller)
        );
    }

    /** The 6-digit code of the email. */
    public record TransferCode(String otp) {
        @Override
        public String toString() {
            return "TransferCode[hidden]";
        }
    }
}
