package io.waybill.tariff.quote;

import java.time.LocalDate;

class NoTariffException extends RuntimeException {

    NoTariffException(LocalDate date) {
        super("No tariff in force on " + date);
    }
}
