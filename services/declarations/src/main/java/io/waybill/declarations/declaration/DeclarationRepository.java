package io.waybill.declarations.declaration;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.jpa.repository.Query;

public interface DeclarationRepository extends JpaRepository<Declaration, UUID> {

    Optional<Declaration> findByTraderIdAndClientRef(String traderId, String clientRef);

    /** Newest first. Continues after the last id of the previous page, so deep pages stay fast. */
    @Query(
            """
            SELECT new io.waybill.declarations.declaration.DeclarationSummary(
                d.id, d.clientRef, d.status, d.totalValue, d.totalDuty, d.createdAt, size(d.lines))
            FROM Declaration d
            WHERE d.traderId = :traderId
              AND (:status IS NULL OR d.status = :status)
              AND (:after IS NULL OR d.id < :after)
            ORDER BY d.id DESC
            """)
    List<DeclarationSummary> page(String traderId, Status status, UUID after, Limit limit);

    /**
     * Locks the oldest waiting declaration. Rows locked by other officers are skipped, so nobody
     * waits and nobody gets the same one.
     */
    @NativeQuery(
            """
            SELECT * FROM declaration
            WHERE status = 'LODGED' AND lane IN ('YELLOW', 'RED')
            ORDER BY lodged_at
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """)
    Optional<Declaration> lockOldestForOfficer();

    @NativeQuery(
            """
            SELECT id FROM declaration
            WHERE status = 'LODGED' AND lane = 'GREEN'
            ORDER BY lodged_at
            LIMIT :limit
            """)
    List<UUID> oldestGreen(int limit);
}
