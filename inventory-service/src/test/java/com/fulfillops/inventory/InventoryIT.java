package com.fulfillops.inventory;

import static com.fulfillops.common.test.TestUsers.userWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fulfillops.common.event.EventEnvelope;
import com.fulfillops.common.event.EventTypes;
import com.fulfillops.common.event.Topics;
import com.fulfillops.common.test.MessagingIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = {"fulfillops.demo-data.enabled=true",
        "fulfillops.reservations.expiry-check-interval-ms=200"})
@AutoConfigureMockMvc
class InventoryIT extends MessagingIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String[] MANAGER = {"inventory:read", "inventory:write", "report:read"};

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    private ReservationService reservationService;

    @Test
    void reservesOnceForDuplicateAndResentCommands() throws Exception {
        String sku = createStock(10);
        UUID orderId = UUID.randomUUID();
        String command = envelope(EventTypes.RESERVE_INVENTORY, orderId, reserve(orderId, sku, 4));

        send(Topics.RESERVATION_COMMANDS, orderId, command);
        send(Topics.RESERVATION_COMMANDS, orderId, command);
        send(Topics.RESERVATION_COMMANDS, orderId,
                envelope(EventTypes.RESERVE_INVENTORY, orderId, reserve(orderId, sku, 4)));

        // The identical event is dropped; the re-sent command gets the original answer again.
        awaitResults(orderId, EventTypes.INVENTORY_RESERVED, 2);
        assertStock(sku, 6, 4);
    }

    @Test
    void rejectsWhenStockIsInsufficientAndHoldsNothing() throws Exception {
        String sku = createStock(3);
        UUID orderId = UUID.randomUUID();
        send(Topics.RESERVATION_COMMANDS, orderId,
                envelope(EventTypes.RESERVE_INVENTORY, orderId, reserve(orderId, sku, 4)));

        awaitResults(orderId, EventTypes.INVENTORY_REJECTED, 1);
        assertStock(sku, 3, 0);
    }

    @Test
    void releasesStockOnceForRepeatedReleases() throws Exception {
        String sku = createStock(10);
        UUID orderId = reserveForOrder(sku, 4);
        for (int attempt = 0; attempt < 2; attempt++) {
            send(Topics.RELEASE_COMMANDS, orderId, envelope(EventTypes.RELEASE_INVENTORY, orderId,
                    Map.of("orderId", orderId, "reason", "cancelled")));
        }
        awaitResults(orderId, EventTypes.INVENTORY_RELEASED, 2);
        assertStock(sku, 10, 0);
    }

    @Test
    void refusesReservationThatArrivesAfterItsRelease() throws Exception {
        String sku = createStock(10);
        UUID orderId = UUID.randomUUID();
        reservationService.releaseForOrder(orderId, "cancelled early");

        Reservation late = reservationService.reserve(orderId, Reservation.Source.ORDER, Map.of(sku, 4), "system");

        assertThat(late.getStatus()).isEqualTo(Reservation.Status.RELEASED);
        assertStock(sku, 10, 0);
    }

    @Test
    void committedReservationIsConsumedByShipment() throws Exception {
        String sku = createStock(10);
        UUID orderId = reserveForOrder(sku, 4);
        send(Topics.ORDER_CONFIRMED, orderId,
                envelope(EventTypes.ORDER_CONFIRMED, orderId, Map.of("orderId", orderId)));
        await().atMost(TIMEOUT).until(() -> reservationStatus(orderId).equals("COMMITTED"));

        send(Topics.FULFILLMENT_STATUS, orderId,
                envelope(EventTypes.ORDER_SHIPPED, orderId, Map.of("orderId", orderId)));
        await().atMost(TIMEOUT).until(() -> reservationStatus(orderId).equals("CONSUMED"));
        assertStock(sku, 6, 0);
    }

    @Test
    void expiresUnconfirmedReservationAndReturnsStock() throws Exception {
        String sku = createStock(10);
        UUID orderId = reserveForOrder(sku, 4);
        jdbcTemplate.update("UPDATE reservations SET expires_at = now() - interval '1 second' WHERE reference_id = ?",
                orderId);

        awaitResults(orderId, EventTypes.RESERVATION_EXPIRED, 1);
        assertStock(sku, 10, 0);
    }

    @Test
    void concurrentReservationsNeverOversell() throws Exception {
        String sku = createStock(50);
        List<Reservation.Status> outcomes = runConcurrently(200, index -> reservationService.reserve(
                UUID.randomUUID(), Reservation.Source.MANUAL, Map.of(sku, 1), "load").getStatus());

        assertThat(outcomes).filteredOn(Reservation.Status.HELD::equals).hasSize(50);
        assertThat(outcomes).filteredOn(Reservation.Status.REJECTED::equals).hasSize(150);
        assertStock(sku, 0, 50);
    }

    @Test
    void concurrentMultiSkuReservationsDoNotDeadlock() throws Exception {
        String first = createStock(100);
        String second = createStock(100);
        List<Reservation.Status> outcomes = runConcurrently(100, index -> reservationService.reserve(
                UUID.randomUUID(), Reservation.Source.MANUAL,
                index % 2 == 0 ? Map.of(first, 1, second, 1) : Map.of(second, 1, first, 1), "load").getStatus());

        assertThat(outcomes).containsOnly(Reservation.Status.HELD);
        assertStock(first, 0, 100);
        assertStock(second, 0, 100);
    }

    @Test
    void concurrentDuplicateRequestsReserveOnce() throws Exception {
        String sku = createStock(50);
        UUID referenceId = UUID.randomUUID();
        List<UUID> reservationIds = runConcurrently(20, index -> reservationService.reserve(
                referenceId, Reservation.Source.MANUAL, Map.of(sku, 5), "load").getId());

        assertThat(reservationIds.stream().distinct()).hasSize(1);
        assertStock(sku, 45, 5);
    }

    @Test
    void manualReservationCanBeReleasedOnceThroughTheApi() throws Exception {
        String sku = createStock(10);
        JsonNode reservation = read(send(post("/api/v1/inventory/reservations"), Map.of("referenceId",
                UUID.randomUUID(), "lines", List.of(Map.of("sku", sku, "quantity", 3)))).andExpect(status().isCreated()));
        String path = "/api/v1/inventory/reservations/" + reservation.get("id").asText() + "/release";

        send(post(path), Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RELEASED"));
        send(post(path), Map.of()).andExpect(status().isConflict());
        assertStock(sku, 10, 0);

        send(post("/api/v1/inventory/reservations"), Map.of("referenceId", UUID.randomUUID(), "lines",
                List.of(Map.of("sku", sku, "quantity", 11)))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    void orderReservationCannotBeReleasedManually() throws Exception {
        UUID orderId = reserveForOrder(createStock(10), 1);
        String id = jdbcTemplate.queryForObject("SELECT id FROM reservations WHERE reference_id = ?", String.class,
                orderId);
        send(post("/api/v1/inventory/reservations/" + id + "/release"), Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_RESERVATION"));
    }

    @Test
    void adjustmentsAreRecordedAndCannotMakeStockNegative() throws Exception {
        String sku = createStock(5);
        adjust(sku, -6).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"));
        adjust(sku, 0).andExpect(status().isBadRequest());
        adjust(sku, -2).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(3));

        mockMvc.perform(get("/api/v1/inventory/movements").param("search", sku).with(userWith(MANAGER)))
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.items[0].availableDelta").value(-2))
                .andExpect(jsonPath("$.items[0].availableAfter").value(3));
    }

    @Test
    void publishesLowStockAlertOnlyWhenThresholdIsCrossed() throws Exception {
        String sku = createStock(30);
        adjust(sku, -20);
        adjust(sku, -1);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events WHERE partition_key = ? "
                + "AND event_type = 'LowStockDetected'", Integer.class, sku)).isEqualTo(1);

        mockMvc.perform(get("/api/v1/inventory").param("search", sku).param("lowStock", "true")
                .with(userWith(MANAGER))).andExpect(jsonPath("$.totalItems").value(1));
        String stockId = jdbcTemplate.queryForObject("SELECT id FROM stock_levels WHERE sku = ?", String.class, sku);
        send(patch("/api/v1/inventory/stock-levels/" + stockId), Map.of("reorderThreshold", 2))
                .andExpect(jsonPath("$.lowStock").value(false));
    }

    @Test
    void readsInventoryAndPaginates() throws Exception {
        mockMvc.perform(get("/api/v1/inventory/elc-scan-01").with(userWith(MANAGER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.warehouses.length()").value(3));
        mockMvc.perform(get("/api/v1/inventory/UNKNOWN").with(userWith(MANAGER))).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/inventory").param("search", "ELC-").param("size", "5").with(userWith(MANAGER)))
                .andExpect(jsonPath("$.items.length()").value(5)).andExpect(jsonPath("$.totalItems").value(18));
        mockMvc.perform(get("/api/v1/inventory/reservations").param("status", "HELD").with(userWith(MANAGER)))
                .andExpect(status().isOk());
    }

    @Test
    void summaryMatchesTheStoredRows() throws Exception {
        long available = jdbcTemplate.queryForObject("SELECT sum(available) FROM stock_levels", Long.class);
        mockMvc.perform(get("/api/v1/reports/inventory-summary").with(userWith(MANAGER)))
                .andExpect(jsonPath("$.totalAvailable").value(available));
    }

    @Test
    void managesWarehouses() throws Exception {
        String code = "WH-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Map<String, Object> request = Map.of("code", code, "name", "New", "city", "Ohio City", "region", "Ohio");
        String id = read(send(post("/api/v1/warehouses"), request).andExpect(status().isCreated())).get("id").asText();
        send(post("/api/v1/warehouses"), request).andExpect(status().isConflict());
        send(put("/api/v1/warehouses/" + id), Map.of("name", "Closed", "city", "Ohio City", "region", "Ohio",
                "active", false)).andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void enforcesAuthorization() throws Exception {
        mockMvc.perform(get("/api/v1/inventory")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/inventory").with(userWith("order:create"))).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/inventory/adjustments").with(userWith("inventory:read"))
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"sku":"A","warehouseId":"%s","quantityDelta":1,"reason":"x"}""".formatted(UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    private String createStock(int quantity) throws Exception {
        String sku = "T-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
        adjust(sku, quantity).andExpect(status().isOk());
        return sku;
    }

    private ResultActions adjust(String sku, int delta) throws Exception {
        String warehouseId = jdbcTemplate.queryForObject("SELECT id FROM warehouses WHERE code = 'NJ-EDISON'",
                String.class);
        return send(post("/api/v1/inventory/adjustments"),
                Map.of("sku", sku, "warehouseId", warehouseId, "quantityDelta", delta, "reason", "test"));
    }

    private UUID reserveForOrder(String sku, int quantity) {
        UUID orderId = UUID.randomUUID();
        reservationService.reserve(orderId, Reservation.Source.ORDER, Map.of(sku, quantity), "system");
        return orderId;
    }

    private void assertStock(String sku, int available, int reserved) {
        Map<String, Object> row = jdbcTemplate.queryForMap("SELECT available, reserved FROM stock_levels WHERE sku = ?",
                sku);
        assertThat(row).containsEntry("available", available).containsEntry("reserved", reserved);
    }

    private String reservationStatus(UUID orderId) {
        return jdbcTemplate.queryForObject("SELECT status FROM reservations WHERE reference_id = ?", String.class,
                orderId);
    }

    private void awaitResults(UUID orderId, String eventType, int expected) {
        await().atMost(TIMEOUT).until(() -> jdbcTemplate.queryForObject(
                "SELECT count(*) FROM outbox_events WHERE partition_key = ? AND event_type = ?", Integer.class,
                orderId.toString(), eventType) == expected);
    }

    private Map<String, Object> reserve(UUID orderId, String sku, int quantity) {
        return Map.of("orderId", orderId, "lines", List.of(Map.of("sku", sku, "quantity", quantity)));
    }

    private String envelope(String type, UUID orderId, Object payload) throws Exception {
        return objectMapper.writeValueAsString(new EventEnvelope(UUID.randomUUID(), type, 1, "inventory-test",
                orderId.toString(), Instant.now(), objectMapper.valueToTree(payload)));
    }

    private void send(String topic, UUID key, String message) {
        kafkaTemplate.send(topic, key.toString(), message).join();
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mockMvc.perform(request.with(userWith(MANAGER)).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private JsonNode read(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private <T> List<T> runConcurrently(int tasks, java.util.function.IntFunction<T> task) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(16);
        try {
            List<Callable<T>> callables = IntStream.range(0, tasks).<Callable<T>>mapToObj(i -> () -> task.apply(i))
                    .toList();
            List<T> results = new ArrayList<>();
            for (Future<T> future : executor.invokeAll(callables)) {
                results.add(future.get());
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }
}
