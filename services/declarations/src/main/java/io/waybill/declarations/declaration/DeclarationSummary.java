package io.waybill.declarations.declaration;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

record DeclarationSummary(
        UUID id,
        String clientRef,
        Status status,
        BigDecimal totalValue,
        BigDecimal totalDuty,
        Instant createdAt,
        int lineCount) {}
