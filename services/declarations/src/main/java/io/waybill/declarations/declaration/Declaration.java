package io.waybill.declarations.declaration;

import io.waybill.contracts.RiskAssessed.Lane;
import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.ListIndexBase;
import org.hibernate.annotations.UuidGenerator;

/**
 * A declaration and the only ways it can change. Every change of status goes through {@link
 * #become}, which also writes the audit trail, so the two cannot drift apart.
 */
@Entity
public class Declaration {

    private static final String SYSTEM = "system";

    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String traderId;
    private String clientRef;

    @Enumerated(EnumType.STRING)
    private Status status;

    // empty until the risk service has answered
    @Enumerated(EnumType.STRING)
    private Lane lane;

    private List<String> riskReasons;

    private String officerId;
    private BigDecimal totalValue;
    private BigDecimal totalDuty;
    private Long tariffVersion;

    // two transactions that read the same version cannot both save
    @Version private Long version;

    private Instant createdAt;
    private Instant lodgedAt;

    @ElementCollection
    @CollectionTable(name = "declaration_line", joinColumns = @JoinColumn(name = "declaration_id"))
    @OrderColumn(name = "line_no")
    @ListIndexBase(1)
    private List<Line> lines = new ArrayList<>();

    @OneToMany(mappedBy = "declaration", cascade = CascadeType.PERSIST)
    @OrderBy("id")
    private List<DeclarationEvent> history = new ArrayList<>();

    protected Declaration() {}

    public static Declaration draft(String traderId, String clientRef, List<Line> lines) {
        var declaration = new Declaration();
        declaration.traderId = traderId;
        declaration.clientRef = clientRef;
        declaration.createdAt = Instant.now();
        declaration.setLines(lines);
        declaration.record(Status.DRAFT, traderId, null);
        return declaration;
    }

    public void edit(List<Line> newLines) {
        if (status != Status.DRAFT) {
            throw new IllegalMoveException("Only a draft can be edited, this one is " + status);
        }
        setLines(newLines);
    }

    public void lodge() {
        become(Status.LODGED, traderId, null);
        lodgedAt = Instant.now();
    }

    public void cancel() {
        become(Status.CANCELLED, traderId, null);
    }

    /** Only the first answer counts, so the same event can arrive twice. */
    public void setLane(Lane lane, List<String> reasons) {
        if (this.lane == null) {
            this.lane = lane;
            riskReasons = List.copyOf(reasons);
        }
    }

    /** Green after all needs a person. */
    public void sendToOfficer(String reason) {
        requireGreen();
        lane = Lane.YELLOW;
        riskReasons = List.of(reason);
    }

    public void takeForReview(String officer) {
        become(Status.UNDER_REVIEW, officer, null);
        officerId = officer;
    }

    public void assess(String officer, Duty duty) {
        requireHeldBy(officer);
        assessedBy(officer, duty);
    }

    public void assessGreen(Duty duty) {
        requireGreen();
        assessedBy(SYSTEM, duty);
    }

    private void assessedBy(String actor, Duty duty) {
        become(Status.ASSESSED, actor, null);
        for (int i = 0; i < lines.size(); i++) {
            var line = duty.lines().get(i);
            lines.set(i, lines.get(i).withDuty(line.rate(), line.amount()));
        }
        totalDuty =
                duty.lines().stream()
                        .map(Duty.Line::amount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        tariffVersion = duty.tariffVersion();
    }

    /**
     * Nothing stands between paying and getting the goods, so both moves happen together.
     *
     * @return false when it was released before
     */
    public boolean paid() {
        if (status == Status.RELEASED) {
            return false;
        }
        become(Status.PAID, SYSTEM, null);
        become(Status.RELEASED, SYSTEM, null);
        return true;
    }

    public void reject(String officer, String reason) {
        requireHeldBy(officer);
        become(Status.REJECTED, officer, reason);
    }

    /** Documents can be added until somebody has decided. */
    void requireOpen() {
        if (status != Status.DRAFT && status != Status.LODGED && status != Status.UNDER_REVIEW) {
            throw new IllegalMoveException("Already decided, this one is " + status);
        }
    }

    public void requireGreen() {
        if (status != Status.LODGED || lane != Lane.GREEN) {
            throw new IllegalMoveException("Not waiting in the green lane");
        }
    }

    public void requireHeldBy(String officer) {
        if (status != Status.UNDER_REVIEW) {
            throw new IllegalMoveException("Not under review, this one is " + status);
        }
        if (!officer.equals(officerId)) {
            throw new NotYoursException();
        }
    }

    private void become(Status target, String actor, String reason) {
        if (!status.canBecome(target)) {
            throw new IllegalMoveException(status + " cannot become " + target);
        }
        record(target, actor, reason);
    }

    private void record(Status target, String actor, String reason) {
        history.add(new DeclarationEvent(this, status, target, actor, reason));
        status = target;
    }

    private void setLines(List<Line> newLines) {
        lines.clear();
        lines.addAll(newLines);
        totalValue =
                newLines.stream().map(Line::customsValue).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public UUID id() {
        return id;
    }

    public String traderId() {
        return traderId;
    }

    String clientRef() {
        return clientRef;
    }

    Status status() {
        return status;
    }

    Lane lane() {
        return lane;
    }

    List<String> riskReasons() {
        return riskReasons;
    }

    String officerId() {
        return officerId;
    }

    public BigDecimal totalValue() {
        return totalValue;
    }

    public BigDecimal totalDuty() {
        return totalDuty;
    }

    Long tariffVersion() {
        return tariffVersion;
    }

    /** Null until saved: that is how Spring Data tells an insert from an update. */
    public Long version() {
        return version;
    }

    Instant createdAt() {
        return createdAt;
    }

    public Instant lodgedAt() {
        return lodgedAt;
    }

    public List<Line> lines() {
        return List.copyOf(lines);
    }

    List<DeclarationEvent> history() {
        return List.copyOf(history);
    }
}
