package com.fulfillops.order;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class SagaWatchdog {

    private static final Logger log = LoggerFactory.getLogger(SagaWatchdog.class);
    private static final int BATCH_SIZE = 100;

    private final SagaRepository sagas;
    private final OrderSaga orderSaga;

    public SagaWatchdog(SagaRepository sagas, OrderSaga orderSaga) {
        this.sagas = sagas;
        this.orderSaga = orderSaga;
    }

    @Scheduled(fixedDelayString = "${fulfillops.saga.watchdog-interval-ms}")
    public void handleOverdueSagas() {
        sagas.findOverdue(Instant.now(), Limit.of(BATCH_SIZE)).forEach(orderId -> {
            try {
                orderSaga.handleTimeout(orderId);
            } catch (RuntimeException exception) {
                log.error("Timeout handling failed for order {}; it will be tried again", orderId, exception);
            }
        });
    }
}
