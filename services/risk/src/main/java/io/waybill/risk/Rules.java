package io.waybill.risk;

import io.waybill.contracts.DeclarationLodged;
import io.waybill.contracts.RiskAssessed.Lane;
import io.waybill.risk.Rule.Finding;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.function.Predicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The invented country's rules. */
@Configuration(proxyBeanMethods = false)
class Rules {

    private static final BigDecimal HIGH_VALUE = new BigDecimal("10000");
    private static final String VEHICLES = "8703";

    @Bean
    Rule highValue() {
        return rule(Lane.YELLOW, "HIGH_VALUE", d -> d.totalValue().compareTo(HIGH_VALUE) > 0);
    }

    /** Less than 1 per unit is suspiciously cheap for anything. */
    @Bean
    Rule undervalued() {
        return rule(
                Lane.YELLOW,
                "UNDERVALUED",
                d ->
                        d.lines().stream()
                                .anyMatch(l -> l.customsValue().compareTo(l.quantity()) < 0));
    }

    @Bean
    Rule vehicles() {
        return rule(
                Lane.RED,
                "VEHICLE",
                d -> d.lines().stream().anyMatch(l -> l.goodsCode().startsWith(VEHICLES)));
    }

    private static Rule rule(Lane lane, String reason, Predicate<DeclarationLodged> applies) {
        return declaration ->
                applies.test(declaration)
                        ? Optional.of(new Finding(lane, reason))
                        : Optional.empty();
    }
}
