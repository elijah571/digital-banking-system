package org.elibanking.accountservice.ledger;

import org.elibanking.accountservice.idempotency.IdempotencyInProgressException;
import org.elibanking.accountservice.idempotency.IdempotencyKeyMismatchException;
import org.elibanking.common.money.CurrencyMismatchException;
import org.elibanking.common.money.InvalidAmountException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Maps ledger rule violations on the internal API to HTTP statuses (wallet-plan 3.2). */
@Slf4j
@RestControllerAdvice(assignableTypes = {LedgerController.class, AdminLedgerController.class, AccountStatementController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LedgerExceptionHandler {

    @ExceptionHandler(LedgerNotFoundException.class)
    ProblemDetail notFound(LedgerNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, e);
    }

    @ExceptionHandler({InvalidPostingException.class, InvalidAmountException.class, CurrencyMismatchException.class})
    ProblemDetail invalid(RuntimeException e) {
        return problem(HttpStatus.BAD_REQUEST, e);
    }

    @ExceptionHandler({InsufficientFundsException.class, IdempotencyConflictException.class,
            IdempotencyKeyMismatchException.class})
    ProblemDetail unprocessable(RuntimeException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, e);
    }

    @ExceptionHandler(LedgerAccessDeniedException.class)
    ProblemDetail forbidden(LedgerAccessDeniedException e) {
        return problem(HttpStatus.FORBIDDEN, e);
    }

    @ExceptionHandler(IdempotencyInProgressException.class)
    ProblemDetail inProgress(IdempotencyInProgressException e) {
        return problem(HttpStatus.CONFLICT, e);
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    ProblemDetail missingHeader(MissingRequestHeaderException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Required request header '" + e.getHeaderName() + "' is missing");
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class})
    ProblemDetail badParameter(Exception e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "A request parameter is missing or has the wrong type");
    }

    @ExceptionHandler({AlreadyReversedException.class, AdjustmentConflictException.class})
    ProblemDetail conflict(RuntimeException e) {
        return problem(HttpStatus.CONFLICT, e);
    }

    /** Any unexpected error on the ledger API: logged server-side with the stack trace; the client gets a generic 500. */
    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) {
        log.error("Unexpected error handling request", e);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred");
        problem.setTitle("Internal Server Error");
        return problem;
    }

    private static ProblemDetail problem(HttpStatus status, RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(status, e.getMessage());
    }
}
