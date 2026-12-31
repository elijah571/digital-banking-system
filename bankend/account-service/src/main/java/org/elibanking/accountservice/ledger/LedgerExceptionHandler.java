package org.elibanking.accountservice.ledger;

import org.elibanking.accountservice.idempotency.IdempotencyInProgressException;
import org.elibanking.accountservice.idempotency.IdempotencyKeyMismatchException;
import org.elibanking.common.money.CurrencyMismatchException;
import org.elibanking.common.money.InvalidAmountException;
import org.elibanking.common.web.ErrorAnswers;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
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

    @ExceptionHandler({InsufficientFundsException.class, AccountNotActiveException.class, IdempotencyConflictException.class,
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

    /** Everything else: a mistake of the caller is a 4xx, and only a mistake of ours is a 500. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e) {
        return ErrorAnswers.of(e, log);
    }

    private static ProblemDetail problem(HttpStatus status, RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(status, e.getMessage());
    }
}
