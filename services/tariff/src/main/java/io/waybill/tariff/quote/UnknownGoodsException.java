package io.waybill.tariff.quote;

import java.util.Collection;
import java.util.List;

class UnknownGoodsException extends RuntimeException {

    private final List<String> goodsCodes;

    UnknownGoodsException(Collection<String> goodsCodes) {
        super("No duty rate for some goods codes");
        this.goodsCodes = List.copyOf(goodsCodes);
    }

    List<String> goodsCodes() {
        return goodsCodes;
    }
}
