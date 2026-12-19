package io.waybill.risk;

import io.waybill.contracts.DeclarationLodged;
import io.waybill.contracts.RiskAssessed.Lane;
import java.util.Optional;

/** One reason to look closer. A new rule is a new bean, nothing else changes. */
interface Rule {

    record Finding(Lane lane, String reason) {}

    Optional<Finding> check(DeclarationLodged declaration);
}
