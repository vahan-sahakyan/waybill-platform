package io.waybill.tariff.quote;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
class QuoteService {

    private final TariffRepository tariffs;

    QuoteService(TariffRepository tariffs) {
        this.tariffs = tariffs;
    }

    // a published version never changes, so reading it in two queries is safe without a transaction
    Quote quote(QuoteRequest request) {
        long version =
                tariffs.versionInForce(request.date())
                        .orElseThrow(() -> new NoTariffException(request.date()));
        Set<String> goodsCodes =
                request.lines().stream()
                        .map(QuoteRequest.Line::goodsCode)
                        .collect(Collectors.toSet());
        Rates rates = tariffs.rates(version, goodsCodes);

        List<Quote.Line> lines = new ArrayList<>();
        Set<String> unknown = new TreeSet<>();
        for (QuoteRequest.Line line : request.lines()) {
            Optional<BigDecimal> rate = rates.find(line.goodsCode(), line.origin());
            if (rate.isPresent()) {
                lines.add(
                        new Quote.Line(
                                line.lineNo(), rate.get(), duty(line.customsValue(), rate.get())));
            } else {
                unknown.add(line.goodsCode());
            }
        }
        if (!unknown.isEmpty()) {
            throw new UnknownGoodsException(unknown);
        }
        return new Quote(version, lines);
    }

    private static BigDecimal duty(BigDecimal customsValue, BigDecimal ratePercent) {
        return customsValue
                .multiply(ratePercent)
                .movePointLeft(2)
                .setScale(2, RoundingMode.HALF_UP);
    }
}
