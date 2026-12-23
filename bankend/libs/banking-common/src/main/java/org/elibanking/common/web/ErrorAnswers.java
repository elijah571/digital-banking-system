package org.elibanking.common.web;

import org.slf4j.Logger;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Comparator;

/**
 * The answer for an error that no other handler knows. A mistake of the caller (a bad body, a missing header, a wrong method) gets
 * its own 4xx. Only a mistake of ours is a 500, and only that is logged as an error, so an alert on errors means something (ERR-1).
 */
public final class ErrorAnswers {

    private ErrorAnswers() {
    }

    public static ResponseEntity<ProblemDetail> of(Exception e, Logger log) {
        if (e instanceof BindException invalid) {   // also MethodArgumentNotValidException
            return answer(HttpStatus.BAD_REQUEST, firstMessage(invalid));
        }
        if (e instanceof HttpMessageNotReadableException) {
            return answer(HttpStatus.BAD_REQUEST, "The request body is missing or is not valid JSON");
        }
        if (e instanceof MethodArgumentTypeMismatchException wrongType) {
            return answer(HttpStatus.BAD_REQUEST, "Parameter '" + wrongType.getName() + "' has the wrong type");
        }
        if (e instanceof AccessDeniedException) {
            return answer(HttpStatus.FORBIDDEN, "You do not have permission to do this");
        }
        if (e instanceof ErrorResponse known && known.getStatusCode().is4xxClientError()) {
            return answer(known.getStatusCode(), known.getBody().getDetail(), known.getHeaders());
        }
        log.error("Unexpected error handling request", e);
        return answer(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred");   // no internals for the client
    }

    /** The first message by field name, so the same bad request always gives the same answer. */
    private static String firstMessage(BindException invalid) {
        return invalid.getFieldErrors().stream()
                .min(Comparator.comparing(FieldError::getField))
                .filter(error -> !error.isBindingFailure())
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .orElse("Request validation failed");
    }

    private static ResponseEntity<ProblemDetail> answer(HttpStatusCode status, String detail) {
        return answer(status, detail, HttpHeaders.EMPTY);
    }

    private static ResponseEntity<ProblemDetail> answer(HttpStatusCode status, String detail, HttpHeaders headers) {
        return ResponseEntity.status(status).headers(headers).body(ProblemDetail.forStatusAndDetail(status, detail));
    }
}
