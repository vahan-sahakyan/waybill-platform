package io.waybill.declarations.declaration;

import io.waybill.contracts.RiskAssessed.Lane;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

/** A declaration as the API shows it. Built inside the transaction, so nothing loads later. */
public record DeclarationView(
        UUID id,
        String clientRef,
        Status status,
        long version,
        Lane lane,
        List<String> riskReasons,
        String officer,
        BigDecimal totalValue,
        BigDecimal totalDuty,
        Long tariffVersion,
        Instant createdAt,
        Instant lodgedAt,
        List<LineView> lines,
        List<Move> history) {

    record LineView(
            int lineNo,
            String goodsCode,
            String description,
            String origin,
            BigDecimal quantity,
            BigDecimal customsValue,
            BigDecimal dutyRate,
            BigDecimal dutyAmount) {}

    record Move(Status from, Status to, String actor, String reason, Instant at) {}

    static DeclarationView of(Declaration d) {
        List<Line> lines = d.lines();
        return new DeclarationView(
                d.id(),
                d.clientRef(),
                d.status(),
                d.version(),
                d.lane(),
                d.riskReasons(),
                d.officerId(),
                d.totalValue(),
                d.totalDuty(),
                d.tariffVersion(),
                d.createdAt(),
                d.lodgedAt(),
                IntStream.range(0, lines.size()).mapToObj(i -> line(i + 1, lines.get(i))).toList(),
                d.history().stream()
                        .map(e ->
                                new Move(
                                        e.fromStatus(),
                                        e.toStatus(),
                                        e.actor(),
                                        e.reason(),
                                        e.at()))
                        .toList());
    }

    private static LineView line(int lineNo, Line l) {
        return new LineView(
                lineNo,
                l.goodsCode(),
                l.description(),
                l.origin(),
                l.quantity(),
                l.customsValue(),
                l.dutyRate(),
                l.dutyAmount());
    }
}
