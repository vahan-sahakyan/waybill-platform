package io.waybill.tariff.quote;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalLong;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class TariffRepository {

    private final JdbcClient jdbc;

    TariffRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    OptionalLong versionInForce(LocalDate date) {
        return jdbc
                .sql(
                        """
                        SELECT id FROM tariff_version
                        WHERE published_at IS NOT NULL AND valid_from <= :date
                        ORDER BY valid_from DESC
                        LIMIT 1
                        """)
                .param("date", date)
                .query(Long.class)
                .stream()
                .mapToLong(Long::longValue)
                .findFirst();
    }

    /** One query however many lines the request has. */
    Rates rates(long version, Collection<String> goodsCodes) {
        Map<Rates.Key, BigDecimal> percentByKey = new HashMap<>();
        jdbc.sql(
                        """
                        SELECT goods_code, origin, rate_percent FROM tariff_rate
                        WHERE version_id = :version AND goods_code IN (:goodsCodes)
                        """)
                .param("version", version)
                .param("goodsCodes", goodsCodes)
                .query(row -> {
                    percentByKey.put(
                            new Rates.Key(row.getString("goods_code"), row.getString("origin")),
                            row.getBigDecimal("rate_percent"));
                });
        return new Rates(percentByKey);
    }
}
