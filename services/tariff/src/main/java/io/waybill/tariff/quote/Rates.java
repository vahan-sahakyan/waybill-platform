package io.waybill.tariff.quote;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

/** The rates of one tariff version for the goods codes of one request. */
record Rates(Map<Key, BigDecimal> percentByKey) {

    private static final String ANY_ORIGIN = null;

    record Key(String goodsCode, String origin) {}

    /** An exact origin beats the rate for any origin. */
    Optional<BigDecimal> find(String goodsCode, String origin) {
        return Optional.ofNullable(percentByKey.get(new Key(goodsCode, origin)))
                .or(() -> Optional.ofNullable(percentByKey.get(new Key(goodsCode, ANY_ORIGIN))));
    }
}
