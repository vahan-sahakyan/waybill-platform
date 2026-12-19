package io.waybill.gateway;

import java.net.SocketTimeoutException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;

/** What the caller gets when the service behind does not answer. */
@RestControllerAdvice
class Unreachable {

    private static final Logger log = LoggerFactory.getLogger(Unreachable.class);

    @ExceptionHandler
    ProblemDetail handle(ResourceAccessException e) {
        log.warn("no answer from a service: {}", e.getMessage());
        var cause = e.getCause();
        boolean slow =
                cause instanceof SocketTimeoutException
                        || cause instanceof HttpTimeoutException
                                && !(cause instanceof HttpConnectTimeoutException);
        // with a 504 the request may have been carried out, with a 503 it never arrived
        return ProblemDetail.forStatus(
                slow ? HttpStatus.GATEWAY_TIMEOUT : HttpStatus.SERVICE_UNAVAILABLE);
    }
}
