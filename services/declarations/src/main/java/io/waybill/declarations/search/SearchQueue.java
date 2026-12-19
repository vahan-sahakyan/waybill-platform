package io.waybill.declarations.search;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Which declarations have changed. A trigger adds them, see V5__search_queue.sql. */
@Repository
class SearchQueue {

    private final JdbcClient jdbc;

    SearchQueue(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    record Entry(long id, UUID declarationId) {}

    /** A declaration at one version. */
    record Versioned(long version, IndexedDeclaration declaration) {}

    List<Entry> oldest(int limit) {
        return jdbc.sql("SELECT id, declaration_id FROM search_queue ORDER BY id LIMIT ?")
                .param(limit)
                .query(Entry.class)
                .list();
    }

    /** Seconds the oldest change has been waiting. Zero when the index has everything. */
    double age() {
        return jdbc.sql(
                        """
                        SELECT coalesce(
                            (SELECT extract(epoch FROM now() - queued_at)
                             FROM search_queue ORDER BY id LIMIT 1), 0)
                        """)
                .query(Double.class)
                .single();
    }

    void remove(List<Entry> done) {
        jdbc.sql("DELETE FROM search_queue WHERE id IN (:ids)")
                .param("ids", done.stream().map(Entry::id).toList())
                .update();
    }

    void addAll() {
        jdbc.sql(
                        """
                        INSERT INTO search_queue (declaration_id)
                        SELECT id FROM declaration WHERE lodged_at IS NOT NULL
                        """)
                .update();
    }

    /** As they are now, not as they were when the entry was added. */
    List<Versioned> read(List<Entry> entries) {
        return jdbc.sql(
                        """
                        SELECT d.*, l.goods, l.goods_codes, l.origins
                        FROM declaration d
                        CROSS JOIN LATERAL (
                            SELECT array_agg(description ORDER BY line_no) AS goods,
                                   array_agg(DISTINCT goods_code) AS goods_codes,
                                   array_agg(DISTINCT origin::text) AS origins
                            FROM declaration_line WHERE declaration_id = d.id
                        ) l
                        WHERE d.id IN (:ids)
                        """)
                .param("ids", entries.stream().map(Entry::declarationId).distinct().toList())
                .query(SearchQueue::toDeclaration)
                .list();
    }

    private static Versioned toDeclaration(ResultSet row, int number) throws SQLException {
        return new Versioned(
                row.getLong("version"),
                new IndexedDeclaration(
                        row.getString("id"),
                        row.getString("trader_id"),
                        row.getString("client_ref"),
                        row.getString("status"),
                        row.getString("lane"),
                        row.getString("officer_id"),
                        row.getObject("total_value", BigDecimal.class),
                        row.getObject("total_duty", BigDecimal.class),
                        row.getObject("lodged_at", OffsetDateTime.class).toInstant(),
                        strings(row, "goods"),
                        strings(row, "goods_codes"),
                        strings(row, "origins")));
    }

    private static List<String> strings(ResultSet row, String column) throws SQLException {
        return List.of((String[]) row.getArray(column).getArray());
    }
}
