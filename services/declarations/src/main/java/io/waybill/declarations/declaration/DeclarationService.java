package io.waybill.declarations.declaration;

import io.waybill.contracts.DeclarationLodged;
import io.waybill.messaging.Outbox;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What a trader can do with their own declarations. */
@Service
public class DeclarationService {

    private static final int PAGE_SIZE = 50;

    /** Higher than every real id: the first page starts here. */
    private static final UUID NEWEST = new UUID(-1, -1);

    private final DeclarationRepository declarations;
    private final Outbox outbox;

    DeclarationService(DeclarationRepository declarations, Outbox outbox) {
        this.declarations = declarations;
        this.outbox = outbox;
    }

    record Created(UUID id, boolean isNew) {}

    /**
     * Safe to repeat: the unique constraint decides, not a check beforehand, so two simultaneous
     * requests also end with one declaration. Not transactional on purpose: after the constraint
     * fails, its transaction is unusable and the lookup needs a new one.
     */
    Created create(String traderId, String clientRef, List<Line> lines) {
        try {
            var draft = Declaration.draft(traderId, clientRef, lines);
            return new Created(declarations.saveAndFlush(draft).id(), true);
        } catch (DataIntegrityViolationException e) {
            return declarations
                    .findByTraderIdAndClientRef(traderId, clientRef)
                    .map(existing -> new Created(existing.id(), false))
                    .orElseThrow(() -> e);
        }
    }

    @Transactional
    public void edit(String traderId, UUID id, long expectedVersion, List<Line> lines) {
        var declaration = own(traderId, id);
        if (declaration.version() != expectedVersion) {
            throw new ChangedMeanwhileException(expectedVersion, declaration.version());
        }
        declaration.edit(lines);
    }

    @Transactional
    public void lodge(String traderId, UUID id) {
        var declaration = own(traderId, id);
        declaration.lodge();
        outbox.add(DeclarationLodged.TOPIC, id, lodged(declaration));
    }

    @Transactional
    public void cancel(String traderId, UUID id) {
        own(traderId, id).cancel();
    }

    @Transactional(readOnly = true)
    public DeclarationView view(String user, boolean officer, UUID id) {
        return DeclarationView.of(officer ? get(id) : own(user, id));
    }

    @Transactional(readOnly = true)
    public void requireReadable(String user, boolean officer, UUID id) {
        if (!officer) {
            own(user, id);
        } else if (!declarations.existsById(id)) {
            throw new NoSuchDeclarationException(id);
        }
    }

    @Transactional(readOnly = true)
    public void requireOpen(String traderId, UUID id) {
        own(traderId, id).requireOpen();
    }

    @Transactional(readOnly = true)
    List<DeclarationSummary> page(String traderId, Status status, UUID after) {
        var before = after == null ? NEWEST : after;
        var limit = Limit.of(PAGE_SIZE);
        return status == null
                ? declarations.page(traderId, before, limit)
                : declarations.page(traderId, status, before, limit);
    }

    private static DeclarationLodged lodged(Declaration d) {
        return new DeclarationLodged(
                d.id(),
                d.traderId(),
                d.lodgedAt(),
                d.totalValue(),
                d.lines().stream()
                        .map(l ->
                                new DeclarationLodged.Line(
                                        l.goodsCode(), l.origin(), l.quantity(), l.customsValue()))
                        .toList());
    }

    // someone else's declaration looks like a missing one, so ids cannot be probed
    private Declaration own(String traderId, UUID id) {
        return declarations
                .findById(id)
                .filter(d -> d.traderId().equals(traderId))
                .orElseThrow(() -> new NoSuchDeclarationException(id));
    }

    private Declaration get(UUID id) {
        return declarations.findById(id).orElseThrow(() -> new NoSuchDeclarationException(id));
    }
}
