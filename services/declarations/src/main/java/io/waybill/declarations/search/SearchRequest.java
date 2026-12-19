package io.waybill.declarations.search;

import io.waybill.contracts.RiskAssessed.Lane;
import io.waybill.declarations.declaration.Status;
import java.time.LocalDate;

/**
 * Every part is optional.
 *
 * @param q words of a goods description, a goods code or its beginning, a reference, or a trader
 * @param after the {@code next} of the page before
 */
record SearchRequest(
        String q,
        Status status,
        Lane lane,
        String origin,
        String trader,
        LocalDate from,
        LocalDate to,
        Cursor after) {}
