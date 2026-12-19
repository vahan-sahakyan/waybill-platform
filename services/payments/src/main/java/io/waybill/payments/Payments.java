package io.waybill.payments;

import io.waybill.contracts.DeclarationAssessed;
import io.waybill.contracts.DutyPaid;
import io.waybill.messaging.Outbox;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Matches what is owed with what arrived, in whatever order the two come. Both sides save their
 * row, then check whether the declaration is now paid.
 */
@Service
class Payments {

    private final JdbcClient jdbc;
    private final Outbox outbox;

    Payments(JdbcClient jdbc, Outbox outbox) {
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    @Transactional
    public void owe(DeclarationAssessed assessed) {
        lock(assessed.declarationId());
        jdbc.sql(
                        """
                        INSERT INTO due (declaration_id, trader_id, amount) VALUES (?, ?, ?)
                        ON CONFLICT (declaration_id) DO NOTHING
                        """)
                .params(assessed.declarationId(), assessed.traderId(), assessed.totalDuty())
                .update();
        settle(assessed.declarationId());
    }

    /** Safe to repeat: the bank's reference decides whether a payment is new. */
    @Transactional
    public void receive(BankPayment payment, BankPayment.Source source) {
        lock(payment.declarationId());
        int inserted =
                jdbc.sql(
                                """
                                INSERT INTO bank_payment (bank_ref, declaration_id, amount, paid_at, source)
                                VALUES (?, ?, ?, ?::timestamptz, ?)
                                ON CONFLICT (bank_ref) DO NOTHING
                                """)
                        .params(
                                payment.bankRef(),
                                payment.declarationId(),
                                payment.amount(),
                                payment.paidAt().toString(),
                                source.name())
                        .update();
        if (inserted == 0 && !sameAsStored(payment)) {
            throw new ConflictingPaymentException(payment.bankRef());
        }
        settle(payment.declarationId());
    }

    /**
     * One declaration at a time. Without this, two halves that arrive together each see only
     * themselves, and nobody notices that the sum is complete. A row lock is not enough: the row in
     * {@code due} may not exist yet.
     */
    private void lock(UUID declarationId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")
                .param(declarationId.toString())
                .query(row -> {});
    }

    // the update finds the row only once, so the event is sent only once
    private void settle(UUID declarationId) {
        int paid =
                jdbc.sql(
                                """
                                UPDATE due SET paid_at = now()
                                WHERE declaration_id = :id AND paid_at IS NULL
                                  AND amount <= (SELECT coalesce(sum(amount), 0) FROM bank_payment
                                                 WHERE declaration_id = :id)
                                """)
                        .param("id", declarationId)
                        .update();
        if (paid == 1) {
            outbox.add(DutyPaid.TOPIC, declarationId, new DutyPaid(declarationId));
        }
    }

    private boolean sameAsStored(BankPayment payment) {
        return jdbc.sql(
                        """
                        SELECT declaration_id = ? AND amount = ? FROM bank_payment WHERE bank_ref = ?
                        """)
                .params(payment.declarationId(), payment.amount(), payment.bankRef())
                .query(Boolean.class)
                .single();
    }
}
