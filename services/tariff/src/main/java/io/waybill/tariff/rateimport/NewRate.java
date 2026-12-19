package io.waybill.tariff.rateimport;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * @param origin null for any
 */
record NewRate(OldRate old, String goodsCode, String origin, BigDecimal percent) {

    static class BadRateException extends RuntimeException {
        BadRateException(String reason) {
            super(reason);
        }
    }

    private static final Pattern CODE = Pattern.compile("[0-9]{6}");
    private static final Pattern ORIGIN = Pattern.compile("[A-Z]{2}");
    private static final Pattern RATE = Pattern.compile("[0-9]{1,3}(,[0-9]{1,4})?");
    private static final String ANY_ORIGIN = "**";

    static NewRate from(OldRate old) {
        var code = trim(old.code());
        var origin = trim(old.origin());
        var rate = trim(old.rate());
        if (!CODE.matcher(code).matches()) {
            throw new BadRateException("goods code is not six digits");
        }
        if (!origin.equals(ANY_ORIGIN) && !ORIGIN.matcher(origin).matches()) {
            throw new BadRateException("origin is not a country");
        }
        if (!RATE.matcher(rate).matches()) {
            throw new BadRateException("rate is not a percentage");
        }
        return new NewRate(
                old,
                code.substring(0, 4) + "." + code.substring(4),
                origin.equals(ANY_ORIGIN) ? null : origin,
                new BigDecimal(rate.replace(',', '.')));
    }

    // char columns are filled up with blanks, and an empty text is null in oracle
    private static String trim(String text) {
        return text == null ? "" : text.strip();
    }
}
