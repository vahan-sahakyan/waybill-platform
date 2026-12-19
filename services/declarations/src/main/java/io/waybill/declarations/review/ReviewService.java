package io.waybill.declarations.review;

import io.waybill.contracts.DeclarationAssessed;
import io.waybill.contracts.GoodsReleased;
import io.waybill.contracts.RiskAssessed.Lane;
import io.waybill.declarations.declaration.Declaration;
import io.waybill.declarations.declaration.DeclarationRepository;
import io.waybill.declarations.declaration.Duty;
import io.waybill.declarations.declaration.Line;
import io.waybill.declarations.declaration.NoSuchDeclarationException;
import io.waybill.messaging.Outbox;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The way from lodged to released. Each method is one short transaction. */
@Service
class ReviewService {

    private final DeclarationRepository declarations;
    private final Outbox outbox;

    ReviewService(DeclarationRepository declarations, Outbox outbox) {
        this.declarations = declarations;
        this.outbox = outbox;
    }

    /** What assessing needs to know, copied out so no transaction stays open meanwhile. */
    record Goods(LocalDate lodgedOn, List<Line> lines) {}

    @Transactional
    public Optional<UUID> takeNext(String officer) {
        return declarations
                .lockOldestForOfficer()
                .map(declaration -> {
                    declaration.takeForReview(officer);
                    return declaration.id();
                });
    }

    @Transactional(readOnly = true)
    public Goods goodsHeldBy(String officer, UUID id) {
        var declaration = get(id);
        declaration.requireHeldBy(officer);
        return goods(declaration);
    }

    @Transactional(readOnly = true)
    public Goods greenGoods(UUID id) {
        var declaration = get(id);
        declaration.requireGreen();
        return goods(declaration);
    }

    @Transactional(readOnly = true)
    public List<UUID> oldestGreen(int limit) {
        return declarations.oldestGreen(limit);
    }

    @Transactional
    public void setLane(UUID id, Lane lane, List<String> reasons) {
        get(id).setLane(lane, reasons);
    }

    @Transactional
    public void assessGreen(UUID id, Duty duty) {
        var declaration = get(id);
        declaration.assessGreen(duty);
        announce(declaration);
    }

    @Transactional
    public void paid(UUID id) {
        var declaration = get(id);
        if (declaration.paid()) {
            outbox.add(
                    GoodsReleased.TOPIC,
                    id,
                    new GoodsReleased(
                            id, declaration.traderId(), declaration.totalDuty(), Instant.now()));
        }
    }

    @Transactional
    public void sendToOfficer(UUID id, String reason) {
        get(id).sendToOfficer(reason);
    }

    /** Checks the status again: it may have changed while the tariff service was answering. */
    @Transactional
    public void assess(String officer, UUID id, Duty duty) {
        var declaration = get(id);
        declaration.assess(officer, duty);
        announce(declaration);
    }

    @Transactional
    public void reject(String officer, UUID id, String reason) {
        get(id).reject(officer, reason);
    }

    private void announce(Declaration d) {
        outbox.add(
                DeclarationAssessed.TOPIC,
                d.id(),
                new DeclarationAssessed(d.id(), d.traderId(), d.totalDuty()));
    }

    private static Goods goods(Declaration declaration) {
        return new Goods(
                LocalDate.ofInstant(declaration.lodgedAt(), ZoneOffset.UTC), declaration.lines());
    }

    private Declaration get(UUID id) {
        return declarations.findById(id).orElseThrow(() -> new NoSuchDeclarationException(id));
    }
}
