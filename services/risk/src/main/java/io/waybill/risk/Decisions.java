package io.waybill.risk;

import io.waybill.contracts.DeclarationLodged;
import io.waybill.contracts.RiskAssessed;
import io.waybill.contracts.RiskAssessed.Lane;
import io.waybill.risk.Rule.Finding;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class Decisions {

    private final List<Rule> rules;
    private final JdbcClient jdbc;

    Decisions(List<Rule> rules, JdbcClient jdbc) {
        this.rules = rules;
        this.jdbc = jdbc;
    }

    /** The first decision stands, even if the rules change before the event arrives again. */
    @Transactional
    public RiskAssessed decide(DeclarationLodged declaration) {
        var findings =
                rules.stream()
                        .map(rule -> rule.check(declaration))
                        .flatMap(Optional::stream)
                        .toList();
        var lane =
                findings.stream()
                        .map(Finding::lane)
                        .max(Comparator.naturalOrder())
                        .orElse(Lane.GREEN);
        var reasons = findings.stream().map(Finding::reason).sorted().toArray(String[]::new);

        jdbc.sql(
                        """
                        INSERT INTO decision (declaration_id, lane, reasons) VALUES (?, ?, ?)
                        ON CONFLICT (declaration_id) DO NOTHING
                        """)
                .params(declaration.declarationId(), lane.name(), reasons)
                .update();
        return stored(declaration.declarationId());
    }

    private RiskAssessed stored(UUID declarationId) {
        return jdbc.sql("SELECT lane, reasons FROM decision WHERE declaration_id = ?")
                .param(declarationId)
                .query((row, n) ->
                        new RiskAssessed(
                                declarationId,
                                Lane.valueOf(row.getString("lane")),
                                List.of((String[]) row.getArray("reasons").getArray())))
                .single();
    }
}
