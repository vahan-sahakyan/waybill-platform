package io.waybill.declarations.search;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** What the index knows about a declaration, and what a search returns. */
@JsonInclude(JsonInclude.Include.NON_NULL)
record IndexedDeclaration(
        String id,
        String traderId,
        String clientRef,
        String status,
        String lane,
        String officer,
        BigDecimal totalValue,
        BigDecimal totalDuty,
        Instant lodgedAt,
        List<String> goods,
        List<String> goodsCodes,
        List<String> origins) {}
