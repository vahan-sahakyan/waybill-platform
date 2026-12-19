package io.waybill.declarations.search;

import java.util.List;
import java.util.Map;

/**
 * One page of matches.
 *
 * @param byStatus all matches counted, not only this page
 * @param next empty on the last page
 */
record SearchResult(
        long total,
        List<IndexedDeclaration> declarations,
        Map<String, Long> byStatus,
        Map<String, Long> byLane,
        String next) {}
