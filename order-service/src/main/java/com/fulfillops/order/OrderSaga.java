package com.fulfillops.order;

import com.fulfillops.common.event.EventPublisher;
import com.fulfillops.common.event.EventTypes;
import com.fulfillops.common.event.InvalidEventException;
import com.fulfillops.common.event.Topics;
import com.fulfillops.common.web.CorrelationId;
import com.fulfillops.order.OrderEvents.FulfillmentUpdate;
import com.fulfillops.order.OrderEvents.InventoryReserved;
import com.fulfillops.order.OrderEvents.Line;
import com.fulfillops.order.OrderEvents.OrderConfirmed;
import com.fulfillops.order.OrderEvents.OrderCreated;
import com.fulfillops.order.OrderEvents.OrderReason;
import com.fulfillops.order.OrderEvents.ReserveInventory;
import com.fulfillops.order.SagaInstance.Step;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orchestrates one order across inventory and fulfillment.
 *
 * <p>Every method locks the order first and then looks at its current status. Events that no longer apply are
 * ignored or compensated, so duplicated, late and reordered messages all lead to a consistent result.
 */
@Component
public class OrderSaga {

    private static final Logger log = LoggerFactory.getLogger(OrderSaga.class);
    private static final String SYSTEM_ACTOR = "system";

    private final OrderRepository orders;
    private final OrderHistoryRepository history;
    private final SagaRepository sagas;
    private final EventPublisher eventPublisher;
    private final MeterRegistry meterRegistry;
    private final Duration stepTimeout;
    private final int maxAttempts;

    public OrderSaga(OrderRepository orders, OrderHistoryRepository history, SagaRepository sagas,
                     EventPublisher eventPublisher, MeterRegistry meterRegistry,
                     @Value("${fulfillops.saga.step-timeout}") Duration stepTimeout,
                     @Value("${fulfillops.saga.max-attempts}") int maxAttempts) {
        this.orders = orders;
        this.history = history;
        this.sagas = sagas;
        this.eventPublisher = eventPublisher;
        this.meterRegistry = meterRegistry;
        this.stepTimeout = stepTimeout;
        this.maxAttempts = maxAttempts;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void start(CustomerOrder order, String actor) {
        recordHistory(order, EventTypes.ORDER_CREATED, null, null, actor);
        publish(Topics.ORDER_CREATED, EventTypes.ORDER_CREATED, order, new OrderCreated(order.getId(),
                order.getOrderNumber(), order.getCustomerId(), order.getTotalAmount(), order.getCurrency(), lines(order)));
        transition(order, OrderStatus.RESERVING_INVENTORY, EventTypes.RESERVE_INVENTORY, null, SYSTEM_ACTOR);
        SagaInstance saga = new SagaInstance(order.getId());
        saga.awaitReply(Step.AWAITING_RESERVATION, stepTimeout);
        sagas.save(saga);
        sendReservationCommand(order);
    }

    @Transactional
    public void inventoryReserved(InventoryReserved event) {
        CustomerOrder order = lock(event.orderId());
        switch (order.getStatus()) {
            case RESERVING_INVENTORY -> {
                order.assignWarehouse(event.warehouseCode());
                transition(order, OrderStatus.CONFIRMED, EventTypes.INVENTORY_RESERVED,
                        "Stock reserved in " + event.warehouseCode(), SYSTEM_ACTOR);
                saga(order).awaitFulfillment();
                publish(Topics.ORDER_CONFIRMED, EventTypes.ORDER_CONFIRMED, order, new OrderConfirmed(order.getId(),
                        order.getOrderNumber(), event.warehouseId(), event.warehouseCode(),
                        order.getShippingAddress(), lines(order)));
                meterRegistry.timer("fulfillops.orders.confirmation.time")
                        .record(Duration.between(order.getCreatedAt(), Instant.now()));
            }
            case FAILED, CANCELLED -> {
                note(order, EventTypes.INVENTORY_RESERVED, "Late reservation; releasing the stock again");
                requestRelease(order, "The order was already closed");
            }
            default -> ignore(order, EventTypes.INVENTORY_RESERVED);
        }
    }

    @Transactional
    public void inventoryRejected(OrderReason event) {
        CustomerOrder order = lock(event.orderId());
        if (order.getStatus() != OrderStatus.RESERVING_INVENTORY) {
            ignore(order, EventTypes.INVENTORY_REJECTED);
            return;
        }
        fail(order, EventTypes.INVENTORY_REJECTED, event.reason());
        saga(order).complete();
    }

    @Transactional
    public void reservationExpired(OrderReason event) {
        CustomerOrder order = lock(event.orderId());
        switch (order.getStatus()) {
            case RESERVING_INVENTORY -> {
                fail(order, EventTypes.RESERVATION_EXPIRED, event.reason());
                saga(order).complete();
            }
            case CONFIRMED, PROCESSING -> {
                order.recordFailure(event.reason());
                requestFulfillmentCancellation(order, EventTypes.RESERVATION_EXPIRED, event.reason(), SYSTEM_ACTOR);
            }
            default -> ignore(order, EventTypes.RESERVATION_EXPIRED);
        }
    }

    @Transactional
    public void inventoryReleased(OrderReason event) {
        CustomerOrder order = lock(event.orderId());
        SagaInstance saga = saga(order);
        if (saga.getStep() != Step.AWAITING_RELEASE) {
            ignore(order, EventTypes.INVENTORY_RELEASED);
            return;
        }
        if (order.getStatus() == OrderStatus.CANCELLATION_PENDING) {
            transition(order, OrderStatus.CANCELLED, EventTypes.INVENTORY_RELEASED, "Stock released", SYSTEM_ACTOR);
        } else {
            note(order, EventTypes.INVENTORY_RELEASED, "Stock released");
        }
        saga.complete();
    }

    /** Safe to repeat: an order that is already being cancelled stays unchanged. */
    @Transactional
    public void cancel(UUID orderId, String reason, String actor) {
        CustomerOrder order = lock(orderId);
        if (order.getStatus() == OrderStatus.CANCELLATION_PENDING || order.getStatus() == OrderStatus.CANCELLED) {
            return;
        }
        if (order.getStatus() == OrderStatus.RESERVING_INVENTORY) {
            transition(order, OrderStatus.CANCELLATION_PENDING, EventTypes.ORDER_CANCELLATION_REQUESTED, reason, actor);
            requestRelease(order, reason);
        } else {
            requestFulfillmentCancellation(order, EventTypes.ORDER_CANCELLATION_REQUESTED, reason, actor);
        }
    }

    @Transactional
    public void fulfillmentStarted(FulfillmentUpdate event) {
        CustomerOrder order = lock(event.orderId());
        if (order.getStatus() == OrderStatus.CONFIRMED) {
            transition(order, OrderStatus.PROCESSING, EventTypes.FULFILLMENT_STARTED, "Picking started", SYSTEM_ACTOR);
        } else {
            ignore(order, EventTypes.FULFILLMENT_STARTED);
        }
    }

    @Transactional
    public void orderPacked(FulfillmentUpdate event) {
        CustomerOrder order = lock(event.orderId());
        if (order.getStatus() == OrderStatus.PROCESSING) {
            note(order, EventTypes.ORDER_PACKED, "Items packed");
        } else {
            ignore(order, EventTypes.ORDER_PACKED);
        }
    }

    @Transactional
    public void orderShipped(FulfillmentUpdate event) {
        CustomerOrder order = lock(event.orderId());
        if (order.getStatus() == OrderStatus.CONFIRMED) {
            // The start event was lost to a dead-letter topic. Catch up instead of skipping a state.
            transition(order, OrderStatus.PROCESSING, EventTypes.FULFILLMENT_STARTED, "Inferred from shipment",
                    SYSTEM_ACTOR);
        }
        if (!order.getStatus().canMoveTo(OrderStatus.SHIPPED)) {
            ignore(order, EventTypes.ORDER_SHIPPED);
            return;
        }
        boolean cancellationWasTooLate = order.getStatus() == OrderStatus.CANCELLATION_PENDING;
        order.recordTracking(event.trackingReference());
        transition(order, OrderStatus.SHIPPED, EventTypes.ORDER_SHIPPED, cancellationWasTooLate
                ? "Shipped before the cancellation arrived" : "Tracking " + event.trackingReference(), SYSTEM_ACTOR);
        saga(order).awaitFulfillment();
    }

    @Transactional
    public void orderDelivered(FulfillmentUpdate event) {
        CustomerOrder order = lock(event.orderId());
        if (order.getStatus() != OrderStatus.SHIPPED) {
            ignore(order, EventTypes.ORDER_DELIVERED);
            return;
        }
        transition(order, OrderStatus.DELIVERED, EventTypes.ORDER_DELIVERED, null, SYSTEM_ACTOR);
        saga(order).complete();
    }

    @Transactional
    public void fulfillmentFailed(FulfillmentUpdate event) {
        CustomerOrder order = lock(event.orderId());
        switch (order.getStatus()) {
            case CONFIRMED, PROCESSING -> {
                fail(order, EventTypes.FULFILLMENT_FAILED, event.reason());
                requestRelease(order, event.reason());
            }
            case CANCELLATION_PENDING -> {
                note(order, EventTypes.FULFILLMENT_FAILED, event.reason());
                requestRelease(order, event.reason());
            }
            default -> ignore(order, EventTypes.FULFILLMENT_FAILED);
        }
    }

    @Transactional
    public void fulfillmentCancelled(FulfillmentUpdate event) {
        CustomerOrder order = lock(event.orderId());
        if (saga(order).getStep() != Step.AWAITING_FULFILLMENT_CANCELLATION) {
            ignore(order, EventTypes.FULFILLMENT_CANCELLED);
            return;
        }
        note(order, EventTypes.FULFILLMENT_CANCELLED, "Warehouse work stopped");
        requestRelease(order, "The order was cancelled");
    }

    /** Handles a missing reply. Reservations give up after a limit; compensation never does. */
    @Transactional
    public void handleTimeout(UUID orderId) {
        CustomerOrder order = lock(orderId);
        SagaInstance saga = saga(order);
        if (!saga.isOverdue()) {
            return;
        }
        MDC.put(CorrelationId.MDC_KEY, order.getCorrelationId());
        try {
            meterRegistry.counter("fulfillops.saga.timeouts", "step", saga.getStep().name()).increment();
            log.warn("Saga for order {} timed out in step {} (attempt {})", orderId, saga.getStep(), saga.getAttempts());
            if (saga.getStep() == Step.AWAITING_RESERVATION && saga.getAttempts() >= maxAttempts) {
                fail(order, "ReservationTimedOut", "Inventory did not answer in time");
                requestRelease(order, "The reservation timed out");
                return;
            }
            saga.recordRetry(stepTimeout);
            switch (saga.getStep()) {
                case AWAITING_RESERVATION -> sendReservationCommand(order);
                case AWAITING_FULFILLMENT_CANCELLATION -> sendCancellation(order, "Retry of cancellation");
                case AWAITING_RELEASE -> sendReleaseCommand(order, "Retry of release");
                default -> throw new IllegalStateException("Step " + saga.getStep() + " has no timeout");
            }
        } finally {
            MDC.remove(CorrelationId.MDC_KEY);
        }
    }

    private void requestFulfillmentCancellation(CustomerOrder order, String trigger, String reason, String actor) {
        transition(order, OrderStatus.CANCELLATION_PENDING, trigger, reason, actor);
        saga(order).awaitReply(Step.AWAITING_FULFILLMENT_CANCELLATION, stepTimeout);
        sendCancellation(order, reason);
    }

    private void requestRelease(CustomerOrder order, String reason) {
        saga(order).awaitReply(Step.AWAITING_RELEASE, stepTimeout);
        sendReleaseCommand(order, reason);
    }

    private void fail(CustomerOrder order, String trigger, String reason) {
        order.recordFailure(reason);
        transition(order, OrderStatus.FAILED, trigger, reason, SYSTEM_ACTOR);
    }

    private void transition(CustomerOrder order, OrderStatus next, String trigger, String detail, String actor) {
        OrderStatus previous = order.getStatus();
        order.moveTo(next);
        recordHistory(order, trigger, previous, detail, actor);
        meterRegistry.counter("fulfillops.orders.transitions", "status", next.name()).increment();
    }

    private void note(CustomerOrder order, String trigger, String detail) {
        recordHistory(order, trigger, order.getStatus(), detail, SYSTEM_ACTOR);
    }

    private void recordHistory(CustomerOrder order, String trigger, OrderStatus previous, String detail, String actor) {
        history.save(new OrderHistoryEntry(order.getId(), trigger, previous, order.getStatus(), detail, actor));
    }

    private void ignore(CustomerOrder order, String eventType) {
        meterRegistry.counter("fulfillops.saga.ignored_events", "type", eventType).increment();
        log.info("Event {} does not apply to order {} in status {}", eventType, order.getId(), order.getStatus());
    }

    private void sendReservationCommand(CustomerOrder order) {
        publish(Topics.RESERVATION_COMMANDS, EventTypes.RESERVE_INVENTORY, order,
                new ReserveInventory(order.getId(), lines(order)));
    }

    private void sendReleaseCommand(CustomerOrder order, String reason) {
        publish(Topics.RELEASE_COMMANDS, EventTypes.RELEASE_INVENTORY, order, new OrderReason(order.getId(), reason));
    }

    private void sendCancellation(CustomerOrder order, String reason) {
        publish(Topics.ORDER_CANCELLATION, EventTypes.ORDER_CANCELLATION_REQUESTED, order,
                new OrderReason(order.getId(), reason));
    }

    private void publish(String topic, String eventType, CustomerOrder order, Object payload) {
        eventPublisher.publish(topic, eventType, order.getId().toString(), payload);
    }

    private static List<Line> lines(CustomerOrder order) {
        return order.getItems().stream().map(item -> new Line(item.getSku(), item.getName(), item.getQuantity()))
                .toList();
    }

    private CustomerOrder lock(UUID orderId) {
        return orders.lockById(orderId)
                .orElseThrow(() -> new InvalidEventException("Order " + orderId + " does not exist", null));
    }

    private SagaInstance saga(CustomerOrder order) {
        return sagas.findById(order.getId())
                .orElseThrow(() -> new IllegalStateException("Order " + order.getId() + " has no saga"));
    }
}
