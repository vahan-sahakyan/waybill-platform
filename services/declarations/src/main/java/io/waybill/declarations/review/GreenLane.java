package io.waybill.declarations.review;

import io.waybill.declarations.declaration.IllegalMoveException;
import io.waybill.declarations.tariff.TariffRefusedException;
import io.waybill.declarations.tariff.TariffUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Assesses green declarations without an officer. Works from the database, not from the event:
 * while the tariff service is down they simply wait here, and no Kafka partition is blocked.
 */
@Component
class GreenLane {

    private static final Logger log = LoggerFactory.getLogger(GreenLane.class);
    private static final int BATCH = 50;

    private final ReviewService reviews;
    private final Assessment assessment;

    GreenLane(ReviewService reviews, Assessment assessment) {
        this.reviews = reviews;
        this.assessment = assessment;
    }

    @Scheduled(
            initialDelayString = "${waybill.green-lane.every}",
            fixedDelayString = "${waybill.green-lane.every}")
    void assessWaiting() {
        for (var id : reviews.oldestGreen(BATCH)) {
            try {
                assessment.assessGreen(id);
            } catch (TariffUnavailableException e) {
                log.warn("Green lane waits: {}", e.getMessage());
                return;
            } catch (TariffRefusedException e) {
                reviews.sendToOfficer(id, "NO_DUTY_RATE");
            } catch (IllegalMoveException | OptimisticLockingFailureException e) {
                log.debug("Another instance assessed {} first", id);
            }
        }
    }
}
