package io.waybill.risk;

import static org.assertj.core.api.Assertions.assertThat;

import io.waybill.contracts.DeclarationLodged;
import io.waybill.contracts.RiskAssessed.Lane;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RulesTest {

    private final Rules rules = new Rules();

    @ParameterizedTest
    @CsvSource({
        "0901.21, 10,    1000,     GREEN",
        "0901.21, 10,    10000,    GREEN",
        "0901.21, 10,    10000.01, YELLOW",
        "0901.21, 1000,  1000,     GREEN",
        "0901.21, 1000,  999.99,   YELLOW",
        "8703.23, 1,     5000,     RED",
        "8703.23, 10000, 100,      RED"
    })
    void picksTheMostSuspiciousLane(
            String code, BigDecimal quantity, BigDecimal value, Lane expected) {
        var declaration =
                new DeclarationLodged(
                        UUID.randomUUID(),
                        "trader",
                        Instant.now(),
                        value,
                        List.of(new DeclarationLodged.Line(code, "BR", quantity, value)));
        var lanes =
                List.of(rules.highValue(), rules.undervalued(), rules.vehicles()).stream()
                        .flatMap(rule -> rule.check(declaration).stream())
                        .map(Rule.Finding::lane);
        assertThat(lanes.max(Lane::compareTo).orElse(Lane.GREEN)).isEqualTo(expected);
    }
}
