package io.waybill.payments;

import io.waybill.payments.BankSignature.BadSignatureException;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Called by the bank. Bodies arrive as bytes: the signature covers exactly what was sent, not what
 * is left of it after parsing.
 */
@RestController
@RequestMapping("/v1/bank")
class BankController {

    private final BankSignature signature;
    private final Payments payments;
    private final Reconciliation reconciliation;
    private final JsonMapper json;
    private final Validator validator;

    BankController(
            BankSignature signature,
            Payments payments,
            Reconciliation reconciliation,
            JsonMapper json,
            Validator validator) {
        this.signature = signature;
        this.payments = payments;
        this.reconciliation = reconciliation;
        this.json = json;
        this.validator = validator;
    }

    /** One payment, as it happens. Answers the same for a repeated one, so the bank stops. */
    @PostMapping("/payments")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void paid(
            @RequestHeader(BankSignature.SIGNATURE) String signed,
            @RequestHeader(BankSignature.TIMESTAMP) long timestamp,
            @RequestBody byte[] body) {
        signature.check(signed, timestamp, body);
        payments.receive(
                valid(json.readValue(body, BankPayment.class)), BankPayment.Source.CALLBACK);
    }

    /** Everything the bank has for one day (UTC), sent at night. */
    @PostMapping("/statements/{day}")
    Reconciliation.Report statement(
            @PathVariable LocalDate day,
            @RequestHeader(BankSignature.SIGNATURE) String signed,
            @RequestHeader(BankSignature.TIMESTAMP) long timestamp,
            @RequestBody byte[] body) {
        signature.check(signed, timestamp, body);
        List<BankPayment> lines = json.readValue(body, new TypeReference<>() {});
        lines.forEach(this::valid);
        return reconciliation.compare(day, lines);
    }

    private BankPayment valid(BankPayment payment) {
        var violations = validator.validate(payment);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        return payment;
    }

    @ExceptionHandler
    ProblemDetail notTheBank(BadSignatureException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }

    @ExceptionHandler({JacksonException.class, ConstraintViolationException.class})
    ProblemDetail unreadable(Exception e) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Not a valid payment or statement");
    }

    @ExceptionHandler
    ProblemDetail conflicting(ConflictingPaymentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }
}
