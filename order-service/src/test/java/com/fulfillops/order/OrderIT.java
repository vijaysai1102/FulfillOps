package com.fulfillops.order;

import static com.fulfillops.common.test.TestUsers.user;
import static com.fulfillops.common.test.TestUsers.userWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fulfillops.common.event.EventEnvelope;
import com.fulfillops.common.event.EventTypes;
import com.fulfillops.common.event.Topics;
import com.fulfillops.common.test.MessagingIntegrationTest;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Inventory and fulfillment are played by the test, which allows any event order to be produced. */
@SpringBootTest(properties = {"fulfillops.saga.watchdog-interval-ms=200", "fulfillops.saga.max-attempts=2"})
@AutoConfigureMockMvc
class OrderIT extends MessagingIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final UUID PRODUCT_A = UUID.randomUUID();
    private static final UUID PRODUCT_B = UUID.randomUUID();
    private static final AtomicInteger CATALOG_STATUS = new AtomicInteger(200);
    private static final AtomicInteger CATALOG_CALLS = new AtomicInteger();
    private static final HttpServer CATALOG = startCatalog();

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    private CircuitBreakerRegistry circuitBreakers;

    private final UUID customerId = UUID.randomUUID();

    @DynamicPropertySource
    static void catalogProperties(DynamicPropertyRegistry registry) {
        registry.add("fulfillops.catalog.base-url", () -> "http://localhost:" + CATALOG.getAddress().getPort());
    }

    @AfterAll
    static void stopCatalog() {
        CATALOG.stop(0);
    }

    @BeforeEach
    void resetCatalog() {
        CATALOG_STATUS.set(200);
        CATALOG_CALLS.set(0);
        circuitBreakers.circuitBreaker("catalog").reset();
    }

    @Test
    void createsOrderWithSnapshotTotalsAndReservationCommand() throws Exception {
        JsonNode order = read(create(key(), 2, 1).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RESERVING_INVENTORY"))
                .andExpect(jsonPath("$.totalAmount").value(45.48))
                .andExpect(jsonPath("$.items[0].name").value("Product A")));

        assertThat(eventCount(order, EventTypes.ORDER_CREATED)).isEqualTo(1);
        assertThat(eventCount(order, EventTypes.RESERVE_INVENTORY)).isEqualTo(1);
    }

    @Test
    void repeatedRequestReturnsTheSameOrder() throws Exception {
        String key = key();
        String first = read(create(key, 1, 1)).get("id").asText();
        create(key, 1, 1).andExpect(status().isOk()).andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(first));
        create(key, 5, 1).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void concurrentRepeatedRequestsCreateOneOrder() throws Exception {
        String key = key();
        ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            List<Callable<String>> calls = IntStream.range(0, 16)
                    .<Callable<String>>mapToObj(index -> () -> read(create(key, 1, 1)).get("id").asText()).toList();
            List<String> orderIds = new ArrayList<>();
            for (Future<String> future : executor.invokeAll(calls)) {
                orderIds.add(future.get());
            }
            assertThat(orderIds.stream().distinct()).hasSize(1);
        } finally {
            executor.shutdownNow();
        }
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM orders WHERE customer_id = ?", Integer.class,
                customerId)).isEqualTo(1);
    }

    @Test
    void validatesOrderRequests() throws Exception {
        create(key(), 0, 1).andExpect(status().isBadRequest());
        create("short", 1, 1).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/orders").with(user(customerId, "order:create"))
                .contentType(MediaType.APPLICATION_JSON).content(body(1, 1))).andExpect(status().isBadRequest());
    }

    @Test
    void retriesCatalogThenOpensCircuit() throws Exception {
        CATALOG_STATUS.set(500);
        create(key(), 1, 1).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("CATALOG_UNAVAILABLE"));
        assertThat(CATALOG_CALLS).hasValue(3);

        for (int attempt = 0; attempt < 4; attempt++) {
            create(key(), 1, 1).andExpect(status().isServiceUnavailable());
        }
        assertThat(circuitBreakers.circuitBreaker("catalog").getState()).isEqualTo(CircuitBreaker.State.OPEN);
        int callsBefore = CATALOG_CALLS.get();
        create(key(), 1, 1).andExpect(status().isServiceUnavailable());
        assertThat(CATALOG_CALLS).hasValue(callsBefore);
    }

    @Test
    void sagaCompletesSuccessfully() throws Exception {
        JsonNode order = newOrder();
        reserved(order);
        awaitStatus(order, "CONFIRMED");
        assertThat(eventCount(order, EventTypes.ORDER_CONFIRMED)).isEqualTo(1);

        fulfillment(order, EventTypes.FULFILLMENT_STARTED);
        fulfillment(order, EventTypes.ORDER_PACKED);
        fulfillment(order, EventTypes.ORDER_SHIPPED);
        fulfillment(order, EventTypes.ORDER_DELIVERED);
        awaitStatus(order, "DELIVERED");

        mockMvc.perform(get("/api/v1/orders/{id}/timeline", id(order)).with(user(customerId)))
                .andExpect(jsonPath("$.sagaStep").value("COMPLETED"))
                .andExpect(jsonPath("$.entries.length()").value(7))
                .andExpect(jsonPath("$.entries[6].toStatus").value("DELIVERED"));
    }

    @Test
    void duplicateReservationResultConfirmsOnce() throws Exception {
        JsonNode order = newOrder();
        reserved(order);
        reserved(order);
        fulfillment(order, EventTypes.FULFILLMENT_STARTED);
        awaitStatus(order, "PROCESSING");
        assertThat(eventCount(order, EventTypes.ORDER_CONFIRMED)).isEqualTo(1);
    }

    @Test
    void rejectedReservationFailsTheOrder() throws Exception {
        JsonNode order = newOrder();
        inventory(order, EventTypes.INVENTORY_REJECTED, "Insufficient stock for SKU-A");
        awaitStatus(order, "FAILED");
        mockMvc.perform(get("/api/v1/orders/{id}", id(order)).with(user(customerId)))
                .andExpect(jsonPath("$.failureReason").value("Insufficient stock for SKU-A"))
                .andExpect(jsonPath("$.paymentStatus").value("VOIDED"));
    }

    @Test
    void fulfillmentFailureReleasesStock() throws Exception {
        JsonNode order = newOrder();
        reserved(order);
        awaitStatus(order, "CONFIRMED");
        fulfillment(order, EventTypes.FULFILLMENT_FAILED);
        awaitStatus(order, "FAILED");
        assertThat(sagaStep(order)).isEqualTo("AWAITING_RELEASE");
        assertThat(eventCount(order, EventTypes.RELEASE_INVENTORY)).isEqualTo(1);

        inventory(order, EventTypes.INVENTORY_RELEASED, "released");
        await().atMost(TIMEOUT).until(() -> sagaStep(order).equals("COMPLETED"));
    }

    @Test
    void cancellationStopsFulfillmentThenReleasesStock() throws Exception {
        JsonNode order = newOrder();
        reserved(order);
        awaitStatus(order, "CONFIRMED");
        cancel(order).andExpect(jsonPath("$.status").value("CANCELLATION_PENDING"));
        cancel(order).andExpect(status().isOk());
        assertThat(eventCount(order, EventTypes.RELEASE_INVENTORY)).isZero();

        fulfillment(order, EventTypes.FULFILLMENT_CANCELLED);
        await().atMost(TIMEOUT).until(() -> eventCount(order, EventTypes.RELEASE_INVENTORY) == 1);
        inventory(order, EventTypes.INVENTORY_RELEASED, "released");
        awaitStatus(order, "CANCELLED");
        assertThat(eventCount(order, EventTypes.ORDER_CANCELLATION_REQUESTED)).isEqualTo(1);
    }

    @Test
    void cancellationDuringReservationIgnoresTheLateReservation() throws Exception {
        JsonNode order = newOrder();
        cancel(order).andExpect(jsonPath("$.status").value("CANCELLATION_PENDING"));
        reserved(order);
        inventory(order, EventTypes.INVENTORY_RELEASED, "released");
        awaitStatus(order, "CANCELLED");
        assertThat(eventCount(order, EventTypes.ORDER_CONFIRMED)).isZero();
    }

    @Test
    void shipmentWinsAgainstLateCancellation() throws Exception {
        JsonNode order = newOrder();
        reserved(order);
        fulfillment(order, EventTypes.FULFILLMENT_STARTED);
        awaitStatus(order, "PROCESSING");
        cancel(order);
        fulfillment(order, EventTypes.ORDER_SHIPPED);
        fulfillment(order, EventTypes.CANCELLATION_REJECTED);
        fulfillment(order, EventTypes.ORDER_DELIVERED);
        awaitStatus(order, "DELIVERED");
        assertThat(eventCount(order, EventTypes.RELEASE_INVENTORY)).isZero();
        cancel(order).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_ORDER_TRANSITION"));
    }

    @Test
    void timeoutResendsThenFailsAndLateSuccessIsCompensated() throws Exception {
        JsonNode order = newOrder();
        expireDeadline(order);
        await().atMost(TIMEOUT).until(() -> eventCount(order, EventTypes.RESERVE_INVENTORY) == 2);
        expireDeadline(order);
        awaitStatus(order, "FAILED");
        assertThat(eventCount(order, EventTypes.RELEASE_INVENTORY)).isEqualTo(1);

        reserved(order);
        await().atMost(TIMEOUT).until(() -> eventCount(order, EventTypes.RELEASE_INVENTORY) == 2);
        assertThat(orderStatus(order)).isEqualTo("FAILED");
    }

    @Test
    void missingReleaseReplyIsRequestedAgain() throws Exception {
        JsonNode order = newOrder();
        cancel(order);
        for (int resend = 2; resend <= 4; resend++) {
            int expected = resend;
            expireDeadline(order);
            await().atMost(TIMEOUT).until(() -> eventCount(order, EventTypes.RELEASE_INVENTORY) == expected);
        }
        assertThat(orderStatus(order)).isEqualTo("CANCELLATION_PENDING");
    }

    @Test
    void expiredReservationCancelsConfirmedOrder() throws Exception {
        JsonNode order = newOrder();
        reserved(order);
        inventory(order, EventTypes.RESERVATION_EXPIRED, "expired");
        awaitStatus(order, "CANCELLATION_PENDING");
        assertThat(eventCount(order, EventTypes.ORDER_CANCELLATION_REQUESTED)).isEqualTo(1);
    }

    @Test
    void customersSeeAndCancelOnlyTheirOwnOrders() throws Exception {
        JsonNode order = newOrder();
        mockMvc.perform(get("/api/v1/orders/{id}", id(order)).with(userWith("order:create")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/orders").with(userWith("order:create")))
                .andExpect(jsonPath("$.totalItems").value(0));
        mockMvc.perform(get("/api/v1/orders/{id}", id(order)).with(userWith("order:read-all")))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/orders/{id}/cancel", id(order)).with(userWith("order:read-all")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/orders/{id}/cancel", id(order)).with(userWith("order:read-all", "order:cancel-all")))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/orders").with(userWith("order:read-all")).header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON).content(body(1, 1))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/orders")).andExpect(status().isUnauthorized());
    }

    @Test
    void searchesFiltersAndPaginates() throws Exception {
        JsonNode first = newOrder();
        newOrder();
        newOrder();
        cancel(first);
        mockMvc.perform(get("/api/v1/orders").param("size", "2").with(user(customerId)))
                .andExpect(jsonPath("$.items.length()").value(2)).andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));
        mockMvc.perform(get("/api/v1/orders").param("status", "CANCELLATION_PENDING").with(user(customerId)))
                .andExpect(jsonPath("$.totalItems").value(1));
        mockMvc.perform(get("/api/v1/orders").param("search", first.get("orderNumber").asText())
                .with(user(customerId))).andExpect(jsonPath("$.items[0].id").value(id(first)));
        mockMvc.perform(get("/api/v1/orders").param("to", "2020-01-01T00:00:00Z").with(user(customerId)))
                .andExpect(jsonPath("$.totalItems").value(0));
    }

    @Test
    void reportMatchesTheStoredRows() throws Exception {
        JsonNode order = newOrder();
        reserved(order);
        awaitStatus(order, "CONFIRMED");
        long total = jdbcTemplate.queryForObject("SELECT count(*) FROM orders", Long.class);
        mockMvc.perform(get("/api/v1/reports/order-summary").with(userWith("report:read")))
                .andExpect(jsonPath("$.totalOrders").value(total))
                .andExpect(jsonPath("$.trend[0].created").value(total))
                .andExpect(jsonPath("$.averageConfirmationSeconds").isNumber());
        mockMvc.perform(get("/api/v1/reports/order-summary").param("from", "2030-01-01T00:00:00Z")
                .with(userWith("report:read"))).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/orders/activity").with(userWith("order:read-all"))).andExpect(status().isOk());
    }

    private JsonNode newOrder() throws Exception {
        return read(create(key(), 1, 1).andExpect(status().isCreated()));
    }

    private ResultActions create(String key, int quantityA, int quantityB) throws Exception {
        return mockMvc.perform(post("/api/v1/orders").with(user(customerId, "order:create"))
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                .content(body(quantityA, quantityB)));
    }

    private String body(int quantityA, int quantityB) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "items", List.of(Map.of("productId", PRODUCT_A, "quantity", quantityA),
                        Map.of("productId", PRODUCT_B, "quantity", quantityB)),
                "shippingAddress", Map.of("recipient", "Sam", "addressLine", "1 Main St", "city", "Austin",
                        "region", "Texas", "postalCode", "73301", "country", "US")));
    }

    private ResultActions cancel(JsonNode order) throws Exception {
        return mockMvc.perform(post("/api/v1/orders/{id}/cancel", id(order)).with(user(customerId, "order:create")));
    }

    private void reserved(JsonNode order) throws Exception {
        send(Topics.RESERVATION_RESULTS, EventTypes.INVENTORY_RESERVED, order, Map.of("orderId", id(order),
                "warehouseId", UUID.randomUUID(), "warehouseCode", "NJ-EDISON"));
    }

    private void inventory(JsonNode order, String type, String reason) throws Exception {
        send(Topics.RESERVATION_RESULTS, type, order, Map.of("orderId", id(order), "reason", reason));
    }

    private void fulfillment(JsonNode order, String type) throws Exception {
        send(Topics.FULFILLMENT_STATUS, type, order,
                Map.of("orderId", id(order), "trackingReference", "SIM1", "reason", "damaged"));
        // Results and fulfillment updates use different topics, so wait for each step before sending the next.
        await().atMost(TIMEOUT).until(() -> jdbcTemplate.queryForObject(
                "SELECT count(*) FROM processed_events WHERE aggregate_id = ? AND event_type = ?", Integer.class,
                id(order), type) > 0);
    }

    private void send(String topic, String type, JsonNode order, Object payload) throws Exception {
        kafkaTemplate.send(topic, id(order), objectMapper.writeValueAsString(new EventEnvelope(UUID.randomUUID(), type,
                1, "order-test-trace", id(order), Instant.now(), objectMapper.valueToTree(payload)))).join();
        if (topic.equals(Topics.RESERVATION_RESULTS)) {
            await().atMost(TIMEOUT).until(() -> jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM processed_events WHERE aggregate_id = ? AND event_type = ?", Integer.class,
                    id(order), type) > 0);
        }
    }

    private void expireDeadline(JsonNode order) {
        jdbcTemplate.update("UPDATE saga_instances SET deadline = now() - interval '1 second' WHERE order_id = ?",
                UUID.fromString(id(order)));
    }

    private void awaitStatus(JsonNode order, String expected) {
        await().atMost(TIMEOUT).until(() -> orderStatus(order).equals(expected));
    }

    private String orderStatus(JsonNode order) {
        return jdbcTemplate.queryForObject("SELECT status FROM orders WHERE id = ?", String.class,
                UUID.fromString(id(order)));
    }

    private String sagaStep(JsonNode order) {
        return jdbcTemplate.queryForObject("SELECT step FROM saga_instances WHERE order_id = ?", String.class,
                UUID.fromString(id(order)));
    }

    private int eventCount(JsonNode order, String type) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events WHERE partition_key = ? "
                + "AND event_type = ?", Integer.class, id(order), type);
    }

    private static String id(JsonNode order) {
        return order.get("id").asText();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private JsonNode read(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static HttpServer startCatalog() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.setExecutor(Executors.newFixedThreadPool(8));
            server.createContext("/api/v1/products/batch", exchange -> {
                CATALOG_CALLS.incrementAndGet();
                byte[] body = """
                        [{"id":"%s","sku":"SKU-A","name":"Product A","price":12.99,"currency":"USD","status":"ACTIVE"},
                         {"id":"%s","sku":"SKU-B","name":"Product B","price":19.50,"currency":"USD","status":"ACTIVE"}]
                        """.formatted(PRODUCT_A, PRODUCT_B).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(CATALOG_STATUS.get(), body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
