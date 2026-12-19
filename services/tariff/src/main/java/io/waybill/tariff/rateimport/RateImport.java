package io.waybill.tariff.rateimport;

import io.waybill.tariff.rateimport.NewRate.BadRateException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecutionException;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Brings tariffs that are not in force yet over from the old system, then the process ends. One job
 * per tariff: started again, it goes on where it stopped.
 */
@Component
@ConditionalOnProperty("waybill.rate-import.enabled")
class RateImport implements ApplicationRunner {

    static final int CHUNK = 500;
    static final String JOB = "rate-import";

    /** More than one bad row in a hundred is not a typo, something is wrong with all of them. */
    private static final int ONE_BAD_IN = 100;

    /** Any number, as long as nobody else in this database uses it. */
    private static final long LOCK = 4_201;

    private static final Logger log = LoggerFactory.getLogger(RateImport.class);

    private final OldSystem oldSystem;
    private final DataSource dataSource;
    private final JdbcTemplate jdbc;
    private final JobOperator jobs;
    private final JobRepository repository;
    private final PlatformTransactionManager transactions;

    RateImport(
            OldSystem oldSystem,
            DataSource dataSource,
            JdbcTemplate jdbc,
            JobOperator jobs,
            JobRepository repository,
            PlatformTransactionManager transactions) {
        this.oldSystem = oldSystem;
        this.dataSource = dataSource;
        this.jdbc = jdbc;
        this.jobs = jobs;
        this.repository = repository;
        this.transactions = transactions;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        // postgres gives the lock back when the connection is gone, also after a crash
        try (var connection = dataSource.getConnection();
                var statement = connection.createStatement()) {
            if (!lock(statement)) {
                throw new IllegalStateException("Another import is running");
            }
            try {
                importAll();
            } finally {
                statement.execute("SELECT pg_advisory_unlock(" + LOCK + ")");
            }
        }
    }

    private static boolean lock(java.sql.Statement statement) throws SQLException {
        try (var rows = statement.executeQuery("SELECT pg_try_advisory_lock(" + LOCK + ")")) {
            return rows.next() && rows.getBoolean(1);
        }
    }

    private void importAll() throws Exception {
        // with the lock, a run that says it is still going is one that was killed
        for (var dead : repository.findRunningJobExecutions(JOB)) {
            log.warn("Run {} never finished, it can go on now", dead.getId());
            jobs.recover(dead);
        }
        // a tariff already in force stays as it is: people have paid by it
        var today = LocalDate.now();
        Set<LocalDate> published =
                new HashSet<>(
                        jdbc.queryForList(
                                """
                                SELECT valid_from FROM tariff_version
                                WHERE published_at IS NOT NULL AND valid_from >= ?
                                """,
                                LocalDate.class,
                                today));
        List<LocalDate> failed = new ArrayList<>();
        for (var validFrom : oldSystem.tariffsFrom(today)) {
            if (!published.contains(validFrom) && !importOne(validFrom)) {
                failed.add(validFrom);
            }
        }
        if (!failed.isEmpty()) {
            throw new IllegalStateException("Not imported: " + failed);
        }
    }

    private boolean importOne(LocalDate validFrom) throws Exception {
        var parameters =
                new JobParametersBuilder().addLocalDate("validFrom", validFrom).toJobParameters();
        return jobs.start(job(validFrom), parameters).getStatus() == BatchStatus.COMPLETED;
    }

    private Job job(LocalDate validFrom) throws Exception {
        var draft = new Draft(validFrom, jdbc);
        return new JobBuilder(JOB, repository)
                .start(copy(validFrom, draft))
                .next(publish(validFrom, draft))
                .build();
    }

    private Step copy(LocalDate validFrom, Draft draft) throws Exception {
        return new StepBuilder("copy", repository)
                .<OldRate, NewRate>chunk(CHUNK)
                .transactionManager(transactions)
                .reader(oldSystem.reader(validFrom, CHUNK))
                .processor(NewRate::from)
                .writer(draft)
                .faultTolerant()
                // set aside, and counted at the end. Anything else stops the import
                .skip(BadRateException.class, DuplicateKeyException.class)
                .skipLimit(Long.MAX_VALUE)
                .skipListener(draft)
                .listener((Object) draft)
                // refused below, corrected over there: everything is read again
                .allowStartIfComplete(true)
                .build();
    }

    private Step publish(LocalDate validFrom, Draft draft) {
        return new StepBuilder("publish", repository)
                .tasklet(
                        (contribution, context) -> {
                            long there = oldSystem.count(validFrom);
                            long accepted = draft.accepted();
                            long rejected = draft.rejected();
                            log.info(
                                    "Tariff from {}: {} rates there, {} accepted, {} rejected",
                                    validFrom,
                                    there,
                                    accepted,
                                    rejected);
                            if (accepted + rejected != there) {
                                throw new JobExecutionException("Rates were lost or changed");
                            }
                            if (rejected * ONE_BAD_IN > there) {
                                throw new JobExecutionException("Too many bad rates");
                            }
                            draft.publish();
                            return RepeatStatus.FINISHED;
                        },
                        transactions)
                .build();
    }
}
