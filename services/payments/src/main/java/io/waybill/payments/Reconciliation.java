package io.waybill.payments;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Compares a day of the bank's payments with ours. Payments we missed are added, everything else is
 * only reported: money is corrected by people. Running it twice gives the same report.
 */
@Service
class Reconciliation {

    private static final Logger log = LoggerFactory.getLogger(Reconciliation.class);

    private final Payments payments;
    private final JdbcClient jdbc;

    Reconciliation(Payments payments, JdbcClient jdbc) {
        this.payments = payments;
        this.jdbc = jdbc;
    }

    /**
     * Bank references by what is wrong with them.
     *
     * @param recovered the callback never came, the statement filled the gap
     * @param different the bank has another amount or declaration than we do
     * @param unknownToBank we have it, the bank does not
     * @param nothingOwed there is no assessed declaration for it
     * @param overpaid the declaration got more than it owed
     */
    record Report(
            LocalDate day,
            int lines,
            List<String> recovered,
            List<String> different,
            List<String> unknownToBank,
            List<String> nothingOwed,
            List<String> overpaid) {}

    // each line is its own transaction, so a long statement never locks much at once
    Report compare(LocalDate day, List<BankPayment> statement) {
        var different =
                statement.stream()
                        .filter(line -> !accept(line))
                        .map(BankPayment::bankRef)
                        .sorted()
                        .toList();
        var known = statement.stream().map(BankPayment::bankRef).collect(Collectors.toSet());

        var report =
                new Report(
                        day,
                        statement.size(),
                        ours(day, "p.source = 'STATEMENT'"),
                        different,
                        ours(day, "true").stream().filter(ref -> !known.contains(ref)).toList(),
                        ours(day, "d.declaration_id IS NULL"),
                        ours(
                                day,
                                """
                                d.amount < (SELECT sum(amount) FROM bank_payment
                                            WHERE declaration_id = d.declaration_id)
                                """));
        log.info(
                "Statement {}: {} lines, {} recovered, {} different, {} unknown to the bank, {} with nothing owed, {} overpaid",
                day,
                report.lines(),
                report.recovered().size(),
                report.different().size(),
                report.unknownToBank().size(),
                report.nothingOwed().size(),
                report.overpaid().size());
        return report;
    }

    private boolean accept(BankPayment line) {
        try {
            payments.receive(line, BankPayment.Source.STATEMENT);
            return true;
        } catch (ConflictingPaymentException e) {
            return false;
        }
    }

    /** Our payments of one day that match a condition written in this class. */
    private List<String> ours(LocalDate day, String condition) {
        return jdbc.sql(
                        """
                        SELECT p.bank_ref FROM bank_payment p
                        LEFT JOIN due d ON d.declaration_id = p.declaration_id
                        WHERE p.paid_at >= CAST(:day AS timestamp) AT TIME ZONE 'UTC'
                          AND p.paid_at < (CAST(:day AS timestamp) + INTERVAL '1 day') AT TIME ZONE 'UTC'
                          AND (%s)
                        ORDER BY p.bank_ref
                        """
                                .formatted(condition))
                .param("day", day.toString())
                .query(String.class)
                .list();
    }
}
