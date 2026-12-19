package io.waybill.tariff.rateimport;

import java.time.LocalDate;
import java.util.List;
import org.springframework.batch.core.listener.SkipListener;
import org.springframework.batch.core.listener.StepExecutionListener;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.jdbc.core.JdbcTemplate;

/** A tariff version nobody can see yet, while it is filled. */
class Draft implements ItemWriter<NewRate>, SkipListener<OldRate, NewRate>, StepExecutionListener {

    private final LocalDate validFrom;
    private final JdbcTemplate jdbc;

    Draft(LocalDate validFrom, JdbcTemplate jdbc) {
        this.validFrom = validFrom;
        this.jdbc = jdbc;
    }

    @Override
    public void beforeStep(StepExecution step) {
        if (step.getExecutionContext().containsKey("rates.read.count")) {
            return; // going on where the last run stopped
        }
        jdbc.update(
                "INSERT INTO tariff_version (valid_from) VALUES (?) ON CONFLICT DO NOTHING",
                validFrom);
        jdbc.update(
                """
                DELETE FROM tariff_rate WHERE version_id =
                    (SELECT id FROM tariff_version WHERE valid_from = ? AND published_at IS NULL)
                """,
                validFrom);
        jdbc.update("DELETE FROM rejected_rate WHERE valid_from = ?", validFrom);
    }

    /** The second rate for the same goods is found here: an error would undo the whole chunk. */
    @Override
    public void write(Chunk<? extends NewRate> chunk) {
        List<NewRate> rates = List.copyOf(chunk.getItems());
        int[][] written =
                jdbc.batchUpdate(
                        """
                        INSERT INTO tariff_rate (version_id, goods_code, origin, rate_percent)
                        SELECT id, ?, ?, ? FROM tariff_version
                        WHERE valid_from = ? AND published_at IS NULL
                        ON CONFLICT DO NOTHING
                        """,
                        rates,
                        rates.size(),
                        (statement, rate) -> {
                            statement.setString(1, rate.goodsCode());
                            statement.setString(2, rate.origin());
                            statement.setBigDecimal(3, rate.percent());
                            statement.setObject(4, validFrom);
                        });
        for (int i = 0; i < rates.size(); i++) {
            if (written[0][i] == 0) {
                reject(rates.get(i).old(), "same goods and origin twice");
            }
        }
    }

    @Override
    public void onSkipInProcess(OldRate rate, Throwable e) {
        reject(rate, e.getMessage());
    }

    private void reject(OldRate rate, String reason) {
        jdbc.update(
                """
                INSERT INTO rejected_rate (valid_from, old_id, goods_code, origin, rate, reason)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """,
                validFrom,
                rate.id(),
                rate.code(),
                rate.origin(),
                rate.rate(),
                reason);
    }

    long accepted() {
        return jdbc.queryForObject(
                """
                SELECT count(*) FROM tariff_rate
                WHERE version_id = (SELECT id FROM tariff_version WHERE valid_from = ?)
                """,
                Long.class,
                validFrom);
    }

    long rejected() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM rejected_rate WHERE valid_from = ?", Long.class, validFrom);
    }

    void publish() {
        jdbc.update(
                """
                UPDATE tariff_version SET published_at = now()
                WHERE valid_from = ? AND published_at IS NULL
                """,
                validFrom);
    }
}
