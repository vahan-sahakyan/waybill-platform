package io.waybill.tariff.rateimport;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.batch.infrastructure.item.database.JdbcPagingItemReader;
import org.springframework.batch.infrastructure.item.database.Order;
import org.springframework.batch.infrastructure.item.database.builder.JdbcPagingItemReaderBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The government's old tariff database, which we may only read. */
@Component
@ConditionalOnProperty("waybill.rate-import.enabled")
class OldSystem {

    private final DataSource oracle;
    private final JdbcClient jdbc;

    OldSystem(@Qualifier("oracle") DataSource oracle) {
        this.oracle = oracle;
        this.jdbc = JdbcClient.create(oracle);
    }

    List<LocalDate> tariffsFrom(LocalDate day) {
        return jdbc.sql(
                        """
                        SELECT DISTINCT VALID_FROM FROM TARIFF_RATES
                        WHERE VALID_FROM >= ? ORDER BY VALID_FROM
                        """)
                .param(Date.valueOf(day))
                .query((row, n) -> row.getDate(1).toLocalDate())
                .list();
    }

    long count(LocalDate validFrom) {
        return jdbc.sql("SELECT count(*) FROM TARIFF_RATES WHERE VALID_FROM = ?")
                .param(Date.valueOf(validFrom))
                .query(Long.class)
                .single();
    }

    /** Page by page in the order of the id, so it can go on from the last one it saw. */
    JdbcPagingItemReader<OldRate> reader(LocalDate validFrom, int pageSize) throws Exception {
        var reader =
                new JdbcPagingItemReaderBuilder<OldRate>()
                        .name("rates")
                        .dataSource(oracle)
                        .selectClause("SELECT ID, HS_CODE, ORIGIN, RATE")
                        .fromClause("FROM TARIFF_RATES")
                        .whereClause("WHERE VALID_FROM = :validFrom")
                        .parameterValues(Map.of("validFrom", Date.valueOf(validFrom)))
                        .sortKeys(Map.of("ID", Order.ASCENDING))
                        .pageSize(pageSize)
                        .rowMapper((row, n) ->
                                new OldRate(
                                        row.getLong("ID"),
                                        row.getString("HS_CODE"),
                                        row.getString("ORIGIN"),
                                        row.getString("RATE")))
                        .build();
        reader.afterPropertiesSet();
        return reader;
    }
}
