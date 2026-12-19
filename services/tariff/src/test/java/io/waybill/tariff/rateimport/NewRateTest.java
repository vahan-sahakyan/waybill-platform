package io.waybill.tariff.rateimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.waybill.tariff.rateimport.NewRate.BadRateException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class NewRateTest {

    @ParameterizedTest
    @CsvSource({
        "'090121    ', BR, '7,5', 0901.21, BR, 7.5",
        "090121, **, 12, 0901.21, , 12",
        "090121, **, 0, 0901.21, , 0",
    })
    void reads(String code, String origin, String rate, String goods, String from, String percent) {
        var read = NewRate.from(new OldRate(1, code, origin, rate));
        assertThat(read.goodsCode()).isEqualTo(goods);
        assertThat(read.origin()).isEqualTo(from);
        assertThat(read.percent()).isEqualByComparingTo(percent);
    }

    @ParameterizedTest
    @CsvSource({
        "0901, BR, 7, goods code",
        ", BR, 7, goods code",
        "090121, , 7, origin",
        "090121, B1, 7, origin",
        "090121, BR, , rate",
        "090121, BR, 7.5, rate",
        "090121, BR, -7, rate",
        "090121, BR, free, rate",
    })
    void refuses(String code, String origin, String rate, String about) {
        assertThatExceptionOfType(BadRateException.class)
                .isThrownBy(() -> NewRate.from(new OldRate(1, code, origin, rate)))
                .withMessageStartingWith(about);
    }
}
