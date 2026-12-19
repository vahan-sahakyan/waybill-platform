package io.waybill.notices;

import io.waybill.notices.Notice.Key;
import io.waybill.notices.Notice.Kind;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class NoticeRepository {

    private static final String SELECT =
            """
            SELECT declaration_id, kind, trader_id, total_duty, happened_at, sent_at
            FROM notice
            """;

    private final JdbcClient jdbc;

    NoticeRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void add(Notice notice) {
        jdbc.sql(
                        """
                        INSERT INTO notice (declaration_id, kind, trader_id, total_duty, happened_at)
                        VALUES (?, ?, ?, ?, ?)
                        ON CONFLICT DO NOTHING
                        """)
                .params(
                        notice.declarationId(),
                        notice.kind().name(),
                        notice.traderId(),
                        notice.totalDuty(),
                        notice.happenedAt().atOffset(ZoneOffset.UTC))
                .update();
    }

    Optional<Notice> find(Key key) {
        return jdbc.sql(SELECT + "WHERE declaration_id = ? AND kind = ?")
                .params(key.declarationId(), key.kind().name())
                .query(Notice.class)
                .optional();
    }

    List<Key> unsent(String trader) {
        return jdbc.sql(
                        """
                        SELECT declaration_id, kind FROM notice
                        WHERE trader_id = ? AND sent_at IS NULL
                        """)
                .param(trader)
                .query((row, n) ->
                        new Key(
                                row.getObject("declaration_id", UUID.class),
                                Kind.valueOf(row.getString("kind"))))
                .list();
    }

    void sent(Key key) {
        jdbc.sql(
                        """
                        UPDATE notice SET sent_at = now()
                        WHERE declaration_id = ? AND kind = ? AND sent_at IS NULL
                        """)
                .params(key.declarationId(), key.kind().name())
                .update();
    }

    Optional<String> address(String trader) {
        return jdbc.sql("SELECT email FROM address WHERE trader_id = ?")
                .param(trader)
                .query(String.class)
                .optional();
    }

    void setAddress(String trader, String email) {
        jdbc.sql(
                        """
                        INSERT INTO address (trader_id, email) VALUES (?, ?)
                        ON CONFLICT (trader_id) DO UPDATE SET email = excluded.email, changed_at = now()
                        """)
                .params(trader, email)
                .update();
    }
}
