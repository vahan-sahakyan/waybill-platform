package io.waybill.payments;

/** The bank used one reference for two different payments. */
class ConflictingPaymentException extends RuntimeException {

    ConflictingPaymentException(String bankRef) {
        super("Payment " + bankRef + " is already known with other details");
    }
}
