package com.fulfillops.inventory;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ReservationExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(ReservationExpiryJob.class);
    private static final int BATCH_SIZE = 100;

    private final ReservationRepository reservations;
    private final ReservationService reservationService;

    public ReservationExpiryJob(ReservationRepository reservations, ReservationService reservationService) {
        this.reservations = reservations;
        this.reservationService = reservationService;
    }

    /** Each reservation gets its own transaction so that one failure does not block the others. */
    @Scheduled(fixedDelayString = "${fulfillops.reservations.expiry-check-interval-ms}")
    public void expireReservations() {
        reservations.findExpiredReferences(Instant.now(), Limit.of(BATCH_SIZE)).forEach(referenceId -> {
            try {
                reservationService.expire(referenceId);
            } catch (RuntimeException exception) {
                log.error("Reservation {} could not be expired; it will be tried again", referenceId, exception);
            }
        });
    }
}
