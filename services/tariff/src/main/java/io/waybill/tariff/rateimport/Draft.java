package io.waybill.tariff.rateimport;

import java.time.LocalDate;
import org.springframework.batch.core.listener.SkipListener;
import org.springframework.batch.core.listener.StepExecutionListener;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.dao.DuplicateKeyException;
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

    @Override
    public void write(Chunk<? extends NewRate> rates) {
        jdbc.batchUpdate(
                """
                INSERT INTO tariff_rate (version_id, goods_code, origin, rate_percent)
                SELECT id, ?, ?, ? FROM tariff_version WHERE valid_from = ? AND published_at IS NULL
                """,
                rates.getItems(),
                rates.size(),
                (statement, rate) -> {
                    statement.setString(1, rate.goodsCode());
                    statement.setString(2, rate.origin());
                    statement.setBigDecimal(3, rate.percent());
                    statement.setObject(4, validFrom);
                });
    }

    @Override
    public void onSkipInProcess(OldRate rate, Throwable e) {
        reject(rate, e.getMessage());
    }

    @Override
    public void onSkipInWrite(NewRate rate, Throwable e) {
        reject(
                rate.old(),
                e instanceof DuplicateKeyException ? "same goods and origin twice" : "not stored");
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
