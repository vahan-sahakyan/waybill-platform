package io.waybill.declarations.web;

import io.waybill.declarations.declaration.ChangedMeanwhileException;
import io.waybill.declarations.declaration.IllegalMoveException;
import io.waybill.declarations.declaration.NoSuchDeclarationException;
import io.waybill.declarations.declaration.NotYoursException;
import io.waybill.declarations.search.SearchUnavailableException;
import io.waybill.declarations.tariff.TariffRefusedException;
import io.waybill.declarations.tariff.TariffUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import software.amazon.awssdk.core.exception.SdkException;

@RestControllerAdvice
class ApiErrors {

    private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

    @ExceptionHandler
    ProblemDetail missing(NoSuchDeclarationException e) {
        return problem(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail notYours(NotYoursException e) {
        return problem(HttpStatus.FORBIDDEN, e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail illegalMove(IllegalMoveException e) {
        return problem(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail changedMeanwhile(ChangedMeanwhileException e) {
        return problem(HttpStatus.PRECONDITION_FAILED, e.getMessage());
    }

    // two requests read the same version and the other one saved first
    @ExceptionHandler
    ProblemDetail lostTheRace(OptimisticLockingFailureException e, WebRequest request) {
        var status =
                request.getHeader(HttpHeaders.IF_MATCH) != null
                        ? HttpStatus.PRECONDITION_FAILED
                        : HttpStatus.CONFLICT;
        return problem(status, "The declaration was changed by someone else");
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> tariffUnavailable(TariffUnavailableException e) {
        return tryAgain(10, e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> searchUnavailable(SearchUnavailableException e) {
        return tryAgain(10, e.getMessage());
    }

    // the bucket for documents
    @ExceptionHandler
    ResponseEntity<ProblemDetail> bucketUnavailable(SdkException e) {
        log.warn("No answer from the bucket", e);
        return tryAgain(10, "Documents are not available, try again shortly");
    }

    // no free connection, or a query that took too long
    @ExceptionHandler({CannotCreateTransactionException.class, QueryTimeoutException.class})
    ResponseEntity<ProblemDetail> databaseTooSlow() {
        return tryAgain(5, "Too busy at the moment");
    }

    @ExceptionHandler
    ProblemDetail tariffRefused(TariffRefusedException e) {
        var problem = problem(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
        if (e.problem() != null && e.problem().getProperties() != null) {
            e.problem().getProperties().forEach(problem::setProperty);
        }
        return problem;
    }

    private static ResponseEntity<ProblemDetail> tryAgain(int seconds, String detail) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(seconds))
                .body(problem(HttpStatus.SERVICE_UNAVAILABLE, detail));
    }

    private static ProblemDetail problem(HttpStatus status, String detail) {
        return ProblemDetail.forStatusAndDetail(status, detail);
    }
}
