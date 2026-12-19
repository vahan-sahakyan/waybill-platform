package io.waybill.messaging;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Events to send, stored in the same transaction as the change they describe. */
public class Outbox {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    Outbox(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Fails without a transaction: the event could otherwise be saved without its change. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(String topic, Object key, Object event) {
        jdbc.sql("INSERT INTO outbox (topic, key, payload) VALUES (?, ?, ?)")
                .params(topic, key.toString(), json.writeValueAsString(event))
                .update();
    }

    /** Seconds the oldest event has been waiting. Zero when everything is sent. */
    double age() {
        return jdbc.sql(
                        """
                        SELECT coalesce(
                            (SELECT extract(epoch FROM now() - created_at)
                             FROM outbox ORDER BY id LIMIT 1), 0)
                        """)
                .query(Double.class)
                .single();
    }
}
