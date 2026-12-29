package org.elibanking.notificationservice.security;

import lombok.extern.slf4j.Slf4j;
import org.elibanking.common.web.ErrorAnswers;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** The same error answers as in the other services: a mistake of the caller is a 4xx with a reason. */
@Slf4j
@RestControllerAdvice
public class Errors {

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handle(Exception e) {
        return ErrorAnswers.of(e, log);
    }
}
