package com.fulfillops.fulfillment;

import static com.fulfillops.common.test.TestUsers.userWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fulfillops.common.event.EventEnvelope;
import com.fulfillops.common.event.EventTypes;
import com.fulfillops.common.event.Topics;
import com.fulfillops.common.test.MessagingIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class FulfillmentIT extends MessagingIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String[] OPERATOR = {"fulfillment:read", "fulfillment:write", "report:read"};

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    void completesPickPackShipDeliverWorkflow() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID shipmentId = confirmOrder(orderId, "73301");

        move(shipmentId, "PICKING").andExpect(jsonPath("$.shipment.assignedTo").isNotEmpty());
        move(shipmentId, "PACKED").andExpect(status().isOk());
        move(shipmentId, "SHIPPED").andExpect(jsonPath("$.shipment.trackingReference").isNotEmpty());
        move(shipmentId, "DELIVERED").andExpect(jsonPath("$.shipment.deliveredAt").isNotEmpty())
                .andExpect(jsonPath("$.history.length()").value(5));

        assertThat(publishedEvents(orderId)).containsExactly(EventTypes.FULFILLMENT_STARTED, EventTypes.ORDER_PACKED,
                EventTypes.ORDER_SHIPPED, EventTypes.ORDER_DELIVERED);
    }

    @Test
    void rejectsSkippedAndRepeatedSteps() throws Exception {
        UUID shipmentId = confirmOrder(UUID.randomUUID(), "73301");
        for (String status : List.of("PACKED", "SHIPPED", "DELIVERED")) {
            move(shipmentId, status).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_SHIPMENT_TRANSITION"));
        }
        move(shipmentId, "PICKING").andExpect(status().isOk());
        move(shipmentId, "PICKING").andExpect(status().isConflict());
        move(shipmentId, "CANCELLED").andExpect(status().isBadRequest());
    }

    @Test
    void duplicateConfirmationCreatesOneTask() throws Exception {
        UUID orderId = UUID.randomUUID();
        confirmOrder(orderId, "73301");
        send(Topics.ORDER_CONFIRMED, EventTypes.ORDER_CONFIRMED, orderId, confirmation(orderId, "73301"));
        awaitProcessed(orderId, EventTypes.ORDER_CONFIRMED, 2);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM fulfillment_tasks WHERE order_id = ?",
                Integer.class, orderId)).isEqualTo(1);
    }

    @Test
    void carrierRejectionFailsShipment() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID shipmentId = confirmOrder(orderId, SimulatedShippingProvider.UNDELIVERABLE_POSTAL_CODE);
        move(shipmentId, "PICKING");
        move(shipmentId, "PACKED");
        move(shipmentId, "SHIPPED").andExpect(jsonPath("$.shipment.status").value("FAILED"))
                .andExpect(jsonPath("$.shipment.failureReason").isNotEmpty());
        assertThat(publishedEvents(orderId)).endsWith(EventTypes.FULFILLMENT_FAILED);
    }

    @Test
    void manualFailureNeedsAReason() throws Exception {
        UUID shipmentId = confirmOrder(UUID.randomUUID(), "73301");
        move(shipmentId, "FAILED").andExpect(status().isBadRequest());
        change(shipmentId, Map.of("status", "FAILED", "note", "Damaged during picking"))
                .andExpect(jsonPath("$.shipment.failureReason").value("Damaged during picking"));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void cancelsBeforeShipping(int completedSteps) throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID shipmentId = confirmOrder(orderId, "73301");
        for (String step : List.of("PICKING", "PACKED").subList(0, completedSteps)) {
            move(shipmentId, step).andExpect(status().isOk());
        }
        cancelOrder(orderId, 1);
        assertThat(publishedEvents(orderId)).endsWith(EventTypes.FULFILLMENT_CANCELLED);
        assertThat(shipmentStatus(shipmentId)).isEqualTo("CANCELLED");
    }

    @Test
    void refusesCancellationAfterShipping() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID shipmentId = confirmOrder(orderId, "73301");
        for (String step : List.of("PICKING", "PACKED", "SHIPPED")) {
            move(shipmentId, step);
        }
        cancelOrder(orderId, 1);
        assertThat(publishedEvents(orderId)).endsWith(EventTypes.CANCELLATION_REJECTED);
        assertThat(shipmentStatus(shipmentId)).isEqualTo("SHIPPED");
    }

    @Test
    void cancellationThatOvertakesConfirmationPreventsTheTask() throws Exception {
        UUID orderId = UUID.randomUUID();
        cancelOrder(orderId, 1);
        send(Topics.ORDER_CONFIRMED, EventTypes.ORDER_CONFIRMED, orderId, confirmation(orderId, "73301"));
        awaitProcessed(orderId, EventTypes.ORDER_CONFIRMED, 1);

        assertThat(publishedEvents(orderId)).containsExactly(EventTypes.FULFILLMENT_CANCELLED);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM fulfillment_tasks WHERE order_id = ?",
                Integer.class, orderId)).isZero();
    }

    @Test
    void searchesAssignsAndReports() throws Exception {
        UUID shipmentId = confirmOrder(UUID.randomUUID(), "73301");
        mockMvc.perform(post("/api/v1/shipments/{id}/assign", shipmentId).with(userWith(OPERATOR)))
                .andExpect(jsonPath("$.shipment.assignedTo").isNotEmpty());
        mockMvc.perform(get("/api/v1/shipments").param("status", "PENDING").param("size", "1")
                .param("warehouseCode", "NJ-EDISON").with(userWith(OPERATOR)))
                .andExpect(jsonPath("$.items.length()").value(1));
        mockMvc.perform(get("/api/v1/shipments").param("assignedToMe", "true").with(userWith(OPERATOR)))
                .andExpect(jsonPath("$.totalItems").value(0));
        long total = jdbcTemplate.queryForObject("SELECT count(*) FROM shipments", Long.class);
        mockMvc.perform(get("/api/v1/reports/fulfillment-summary").with(userWith(OPERATOR)))
                .andExpect(jsonPath("$.totalShipments").value(total));
        mockMvc.perform(get("/api/v1/shipments/activity").with(userWith(OPERATOR))).andExpect(status().isOk());
    }

    @Test
    void enforcesAuthorization() throws Exception {
        mockMvc.perform(get("/api/v1/shipments")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/shipments").with(userWith("order:create"))).andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/shipments/{id}/status", UUID.randomUUID()).with(userWith("fulfillment:read"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PICKING\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/shipments/{id}", UUID.randomUUID()).with(userWith(OPERATOR)))
                .andExpect(status().isNotFound());
    }

    private UUID confirmOrder(UUID orderId, String postalCode) throws Exception {
        send(Topics.ORDER_CONFIRMED, EventTypes.ORDER_CONFIRMED, orderId, confirmation(orderId, postalCode));
        awaitProcessed(orderId, EventTypes.ORDER_CONFIRMED, 1);
        return jdbcTemplate.queryForObject("SELECT s.id FROM shipments s JOIN fulfillment_tasks t ON t.id = s.task_id "
                + "WHERE t.order_id = ?", UUID.class, orderId);
    }

    private void cancelOrder(UUID orderId, int expected) throws Exception {
        send(Topics.ORDER_CANCELLATION, EventTypes.ORDER_CANCELLATION_REQUESTED, orderId,
                Map.of("orderId", orderId, "reason", "changed plans"));
        awaitProcessed(orderId, EventTypes.ORDER_CANCELLATION_REQUESTED, expected);
    }

    private static Map<String, Object> confirmation(UUID orderId, String postalCode) {
        return Map.of("orderId", orderId, "orderNumber", "FO-" + orderId.toString().substring(0, 8).toUpperCase(),
                "warehouseId", UUID.randomUUID(), "warehouseCode", "NJ-EDISON",
                "shippingAddress", Map.of("recipient", "Sam", "addressLine", "1 Main St", "city", "Austin",
                        "region", "Texas", "postalCode", postalCode, "country", "US"),
                "lines", List.of(Map.of("sku", "SKU-A", "name", "Product A", "quantity", 2)));
    }

    private ResultActions move(UUID shipmentId, String status) throws Exception {
        return change(shipmentId, Map.of("status", status));
    }

    private ResultActions change(UUID shipmentId, Map<String, Object> body) throws Exception {
        return mockMvc.perform(patch("/api/v1/shipments/{id}/status", shipmentId).with(userWith(OPERATOR))
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)));
    }

    private void send(String topic, String type, UUID orderId, Object payload) throws Exception {
        kafkaTemplate.send(topic, orderId.toString(), objectMapper.writeValueAsString(new EventEnvelope(
                UUID.randomUUID(), type, 1, "fulfillment-test", orderId.toString(), Instant.now(),
                objectMapper.valueToTree(payload)))).join();
    }

    private void awaitProcessed(UUID orderId, String type, int expected) {
        await().atMost(TIMEOUT).until(() -> jdbcTemplate.queryForObject(
                "SELECT count(*) FROM processed_events WHERE aggregate_id = ? AND event_type = ?", Integer.class,
                orderId.toString(), type) == expected);
    }

    private List<String> publishedEvents(UUID orderId) {
        return jdbcTemplate.queryForList("SELECT event_type FROM outbox_events WHERE partition_key = ? "
                + "ORDER BY sequence_number", String.class, orderId.toString());
    }

    private String shipmentStatus(UUID shipmentId) {
        return jdbcTemplate.queryForObject("SELECT status FROM shipments WHERE id = ?", String.class, shipmentId);
    }
}
