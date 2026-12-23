package com.fulfillops.fulfillment;

import com.fulfillops.common.error.ApiException;
import com.fulfillops.common.event.EventPublisher;
import com.fulfillops.common.event.EventTypes;
import com.fulfillops.common.event.Topics;
import com.fulfillops.common.web.PageResponse;
import com.fulfillops.fulfillment.FulfillmentDtos.FulfillmentReport;
import com.fulfillops.fulfillment.FulfillmentDtos.HistoryResponse;
import com.fulfillops.fulfillment.FulfillmentDtos.ShipmentDetailResponse;
import com.fulfillops.fulfillment.FulfillmentDtos.ShipmentResponse;
import com.fulfillops.fulfillment.FulfillmentDtos.StatusCount;
import com.fulfillops.fulfillment.FulfillmentDtos.WarehouseCount;
import com.fulfillops.fulfillment.FulfillmentEvents.CancellationRequested;
import com.fulfillops.fulfillment.FulfillmentEvents.FulfillmentUpdate;
import com.fulfillops.fulfillment.FulfillmentEvents.OrderConfirmed;
import com.fulfillops.fulfillment.ShippingProvider.CarrierRejectedException;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FulfillmentService {

    private static final Logger log = LoggerFactory.getLogger(FulfillmentService.class);
    private static final String SYSTEM_ACTOR = "system";

    private final FulfillmentTaskRepository tasks;
    private final ShipmentRepository shipments;
    private final ShipmentHistoryRepository history;
    private final ShippingProvider shippingProvider;
    private final EventPublisher eventPublisher;
    private final JdbcTemplate jdbcTemplate;
    private final MeterRegistry meterRegistry;

    public FulfillmentService(FulfillmentTaskRepository tasks, ShipmentRepository shipments,
                              ShipmentHistoryRepository history, ShippingProvider shippingProvider,
                              EventPublisher eventPublisher, JdbcTemplate jdbcTemplate, MeterRegistry meterRegistry) {
        this.tasks = tasks;
        this.shipments = shipments;
        this.history = history;
        this.shippingProvider = shippingProvider;
        this.eventPublisher = eventPublisher;
        this.jdbcTemplate = jdbcTemplate;
        this.meterRegistry = meterRegistry;
    }

    @Transactional
    public void createTask(OrderConfirmed order) {
        lockOrder(order.orderId());
        if (wasCancelledEarlier(order.orderId())) {
            log.info("Order {} was cancelled before it was confirmed here; no task is created", order.orderId());
            return;
        }
        if (tasks.existsByOrderId(order.orderId())) {
            return;
        }
        Shipment shipment = shipments.save(new Shipment(tasks.save(new FulfillmentTask(order))));
        record(shipment, null, "Task created", SYSTEM_ACTOR);
    }

    /** Repeated requests get the same answer, so the saga may safely ask again. */
    @Transactional
    public void cancelForOrder(CancellationRequested request) {
        lockOrder(request.orderId());
        Optional<Shipment> existing = shipments.lockByOrderId(request.orderId());
        if (existing.isEmpty()) {
            jdbcTemplate.update("INSERT INTO cancelled_orders (order_id) VALUES (?) ON CONFLICT DO NOTHING",
                    request.orderId());
            publish(EventTypes.FULFILLMENT_CANCELLED, new FulfillmentUpdate(request.orderId(), null, null,
                    request.reason()));
            return;
        }
        Shipment shipment = existing.get();
        if (shipment.getStatus().hasLeftWarehouse()) {
            publish(EventTypes.CANCELLATION_REJECTED, update(shipment, "The shipment has already left the warehouse"));
            return;
        }
        if (shipment.getStatus().canMoveTo(ShipmentStatus.CANCELLED)) {
            ShipmentStatus previous = shipment.getStatus();
            shipment.moveTo(ShipmentStatus.CANCELLED);
            record(shipment, previous, request.reason(), SYSTEM_ACTOR);
        }
        publish(EventTypes.FULFILLMENT_CANCELLED, update(shipment, request.reason()));
    }

    @Transactional
    public void changeStatus(UUID shipmentId, ShipmentStatus next, String note, String actor) {
        if (next == ShipmentStatus.CANCELLED || next == ShipmentStatus.PENDING) {
            throw ApiException.badRequest("STATUS_NOT_SETTABLE", next + " cannot be set directly. Cancel the order instead");
        }
        if (next == ShipmentStatus.FAILED && (note == null || note.isBlank())) {
            throw ApiException.badRequest("REASON_REQUIRED", "A failed shipment needs a reason");
        }
        Shipment shipment = lock(shipmentId);
        ShipmentStatus previous = shipment.getStatus();
        String eventType = switch (next) {
            case PICKING -> {
                shipment.moveTo(next);
                if (shipment.getTask().getAssignedTo() == null) {
                    shipment.getTask().assignTo(actor);
                }
                yield EventTypes.FULFILLMENT_STARTED;
            }
            case PACKED -> {
                shipment.moveTo(next);
                yield EventTypes.ORDER_PACKED;
            }
            case SHIPPED -> handOverToCarrier(shipment);
            case DELIVERED -> {
                shipment.moveTo(next);
                yield EventTypes.ORDER_DELIVERED;
            }
            case FAILED -> {
                shipment.fail(note);
                yield EventTypes.FULFILLMENT_FAILED;
            }
            default -> throw new IllegalStateException("Unhandled status " + next);
        };
        String recordedNote = shipment.getFailureReason() != null ? shipment.getFailureReason() : note;
        record(shipment, previous, recordedNote, actor);
        publish(eventType, update(shipment, recordedNote));
    }

    @Transactional
    public void assign(UUID shipmentId, String operator) {
        Shipment shipment = lock(shipmentId);
        if (shipment.getStatus() != ShipmentStatus.PENDING && shipment.getStatus() != ShipmentStatus.PICKING) {
            throw ApiException.conflict("ASSIGNMENT_CLOSED", "Only pending or picking work can be assigned");
        }
        shipment.getTask().assignTo(operator);
    }

    @Transactional(readOnly = true)
    public PageResponse<ShipmentResponse> search(String search, ShipmentStatus status, String warehouseCode,
                                                 String assignedTo, Pageable pageable) {
        return PageResponse.from(shipments.search(search.trim(), status, warehouseCode, assignedTo, pageable),
                ShipmentResponse::from);
    }

    @Transactional(readOnly = true)
    public ShipmentDetailResponse find(UUID shipmentId) {
        Shipment shipment = shipments.findById(shipmentId)
                .orElseThrow(() -> ApiException.notFound("Shipment", shipmentId));
        return new ShipmentDetailResponse(ShipmentResponse.from(shipment),
                history.findByShipmentIdOrderById(shipmentId).stream().map(HistoryResponse::from).toList());
    }

    @Transactional(readOnly = true)
    public PageResponse<HistoryResponse> activity(Pageable pageable) {
        return PageResponse.from(history.findAll(pageable), HistoryResponse::from);
    }

    @Transactional(readOnly = true)
    public FulfillmentReport summarize() {
        List<StatusCount> statusCounts = jdbcTemplate.query(
                "SELECT status, count(*) AS total FROM shipments GROUP BY status ORDER BY status",
                (row, index) -> new StatusCount(ShipmentStatus.valueOf(row.getString("status")), row.getLong("total")));
        List<WarehouseCount> warehouses = jdbcTemplate.query("""
                SELECT t.warehouse_code, count(*) AS total,
                       count(*) FILTER (WHERE s.status IN ('PENDING', 'PICKING', 'PACKED')) AS open
                FROM shipments s JOIN fulfillment_tasks t ON t.id = s.task_id
                GROUP BY t.warehouse_code ORDER BY t.warehouse_code
                """, (row, index) -> new WarehouseCount(row.getString("warehouse_code"), row.getLong("open"),
                row.getLong("total")));
        Double hoursToShip = jdbcTemplate.queryForObject("""
                SELECT (avg(extract(epoch FROM shipped_at - created_at)) / 3600)::float8
                FROM shipments WHERE shipped_at IS NOT NULL
                """, Double.class);
        return new FulfillmentReport(statusCounts.stream().mapToLong(StatusCount::count).sum(),
                warehouses.stream().mapToLong(WarehouseCount::open).sum(), hoursToShip, statusCounts, warehouses);
    }

    private String handOverToCarrier(Shipment shipment) {
        if (!shipment.getStatus().canMoveTo(ShipmentStatus.SHIPPED)) {
            shipment.moveTo(ShipmentStatus.SHIPPED);
        }
        try {
            shipment.ship(shippingProvider.book(shipment.getId(), shipment.getTask().getShippingAddress()));
            return EventTypes.ORDER_SHIPPED;
        } catch (CarrierRejectedException exception) {
            shipment.fail(exception.getMessage());
            return EventTypes.FULFILLMENT_FAILED;
        }
    }

    private void record(Shipment shipment, ShipmentStatus previous, String note, String actor) {
        history.save(new ShipmentHistoryEntry(shipment.getId(), previous, shipment.getStatus(), note, actor));
        meterRegistry.counter("fulfillops.shipments.transitions", "status", shipment.getStatus().name()).increment();
    }

    private void publish(String eventType, FulfillmentUpdate update) {
        eventPublisher.publish(Topics.FULFILLMENT_STATUS, eventType, update.orderId().toString(), update);
    }

    private static FulfillmentUpdate update(Shipment shipment, String reason) {
        return new FulfillmentUpdate(shipment.getTask().getOrderId(), shipment.getId(),
                shipment.getTrackingReference(), reason);
    }

    private Shipment lock(UUID shipmentId) {
        return shipments.lockById(shipmentId).orElseThrow(() -> ApiException.notFound("Shipment", shipmentId));
    }

    /** Confirmation and cancellation use different topics, so they can be handled at the same time. */
    private void lockOrder(UUID orderId) {
        jdbcTemplate.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> { }, orderId.toString());
    }

    private boolean wasCancelledEarlier(UUID orderId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM cancelled_orders WHERE order_id = ?)", Boolean.class, orderId));
    }
}
