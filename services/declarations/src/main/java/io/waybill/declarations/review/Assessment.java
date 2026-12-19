package io.waybill.declarations.review;

import io.waybill.declarations.tariff.TariffClient;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Reads, asks the tariff service, saves. Deliberately has no {@code @Transactional}: around all
 * three steps it would hold a database connection for as long as the tariff service takes.
 */
@Component
class Assessment {

    private final ReviewService reviews;
    private final TariffClient tariff;

    Assessment(ReviewService reviews, TariffClient tariff) {
        this.reviews = reviews;
        this.tariff = tariff;
    }

    void assess(String officer, UUID id) {
        var goods = reviews.goodsHeldBy(officer, id);
        var duty = tariff.duty(goods.lodgedOn(), goods.lines());
        reviews.assess(officer, id, duty);
    }

    void assessGreen(UUID id) {
        var goods = reviews.greenGoods(id);
        var duty = tariff.duty(goods.lodgedOn(), goods.lines());
        reviews.assessGreen(id, duty);
    }
}
