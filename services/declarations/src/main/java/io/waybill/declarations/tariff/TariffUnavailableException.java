package io.waybill.declarations.tariff;

public class TariffUnavailableException extends RuntimeException {

    TariffUnavailableException(Throwable cause) {
        super("The tariff service is not answering, try again shortly", cause);
    }
}
