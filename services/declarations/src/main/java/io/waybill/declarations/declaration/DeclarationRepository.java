package io.waybill.declarations.declaration;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.jpa.repository.Query;

public interface DeclarationRepository extends JpaRepository<Declaration, UUID> {

    String SUMMARY =
            """
            SELECT new io.waybill.declarations.declaration.DeclarationSummary(
                d.id, d.clientRef, d.status, d.totalValue, d.totalDuty, d.createdAt, size(d.lines))
            FROM Declaration d
            """;

    Optional<Declaration> findByTraderIdAndClientRef(String traderId, String clientRef);

    /**
     * Newest first. Continues after the last id of the previous page, so deep pages stay fast.
     *
     * <p>With and without a status are two queries on purpose: one query with {@code :status IS
     * NULL OR ...} gets one plan for both, and that plan cannot use the index for either.
     */
    @Query(SUMMARY + " WHERE d.traderId = :traderId AND d.id < :before ORDER BY d.id DESC")
    List<DeclarationSummary> page(String traderId, UUID before, Limit limit);

    @Query(
            SUMMARY
                    + " WHERE d.traderId = :traderId AND d.status = :status AND d.id < :before"
                    + " ORDER BY d.id DESC")
    List<DeclarationSummary> page(String traderId, Status status, UUID before, Limit limit);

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
