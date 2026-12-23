package com.fulfillops.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class OrderLifecycleIT {

    private static final Duration EVENT_TIMEOUT = Duration.ofSeconds(60);
    private static final Platform PLATFORM = new Platform();

    private static ApiClient customer;
    private static ApiClient operator;
    private static ApiClient manager;

    private record Stock(int available, int reserved) {
        Stock plus(int availableChange, int reservedChange) {
            return new Stock(available + availableChange, reserved + reservedChange);
        }
    }

    @BeforeAll
    static void startPlatform() throws Exception {
        PLATFORM.start();
        customer = ApiClient.signIn(PLATFORM.gatewayUrl(), "purchasing@northwind.example");
        operator = ApiClient.signIn(PLATFORM.gatewayUrl(), "operator@fulfillops.example");
        manager = ApiClient.signIn(PLATFORM.gatewayUrl(), "inventory@fulfillops.example");
    }

    @AfterAll
    static void stopPlatform() {
        PLATFORM.close();
    }

    @Test
    void deliversAnOrderAndConsumesItsStock() {
        JsonNode product = product("scanner");
        Stock before = stock(product);

        String orderId = placeOrder(product, 2);
        awaitStatus(orderId, "CONFIRMED");
        assertThat(stock(product)).isEqualTo(before.plus(-2, 2));

        String shipmentId = awaitShipment(orderId);
        List.of("PICKING", "PACKED", "SHIPPED", "DELIVERED").forEach(status -> moveShipment(shipmentId, status, null));
        awaitStatus(orderId, "DELIVERED");

        awaitStock(product, before.plus(-2, 0));
        assertThat(eventTypes(orderId)).containsExactly("OrderCreated", "ReserveInventory", "InventoryReserved",
                "FulfillmentStarted", "OrderPacked", "OrderShipped", "OrderDelivered");
    }

    @Test
    void releasesStockWhenAnOrderIsCancelledDuringPicking() {
        JsonNode product = product("goggles");
        Stock before = stock(product);
        String orderId = placeOrder(product, 3);
        awaitStatus(orderId, "CONFIRMED");
        String shipmentId = awaitShipment(orderId);
        moveShipment(shipmentId, "PICKING", null);

        assertThat(customer.send("POST", "/orders/" + orderId + "/cancel", Map.of("reason", "Changed plans"), Map.of()).status())
                .isBetween(200, 202);

        awaitStatus(orderId, "CANCELLED");
        awaitStock(product, before);
        assertThat(operator.get("/shipments/" + shipmentId).at("/shipment/status").asText()).isEqualTo("CANCELLED");
    }

    @Test
    void releasesStockWhenFulfillmentFails() {
        JsonNode product = product("hard hat");
        Stock before = stock(product);
        String orderId = placeOrder(product, 1);
        awaitStatus(orderId, "CONFIRMED");

        moveShipment(awaitShipment(orderId), "FAILED", "Damaged in the warehouse");

        awaitStatus(orderId, "FAILED");
        awaitStock(product, before);
    }

    @Test
    void failsAnOrderThatExceedsStockWithoutReservingAnything() {
        JsonNode product = product("shredder");
        Stock before = stock(product);

        String orderId = placeOrder(product, 9_999);

        awaitStatus(orderId, "FAILED");
        assertThat(customer.get("/orders/" + orderId).required("failureReason").asText()).isNotBlank();
        assertThat(stock(product)).isEqualTo(before);
    }

    @Test
    void createsOneOrderForRepeatedRequests() {
        JsonNode product = product("vest");
        Stock before = stock(product);
        String key = UUID.randomUUID().toString();

        List<ApiClient.Result> results = IntStream.range(0, 8).parallel()
                .mapToObj(attempt -> customer.createOrder(key, product.required("id").asText(), 1)).toList();

        assertThat(results).allMatch(result -> result.status() == 201 || result.status() == 200);
        assertThat(results.stream().map(result -> result.body().required("id").asText()).distinct()).hasSize(1);
        awaitStatus(results.get(0).body().required("id").asText(), "CONFIRMED");
        assertThat(stock(product)).isEqualTo(before.plus(-1, 1));
    }

    @Test
    void reservesEveryOrderExactlyOnceWhenInventoryCrashes() {
        JsonNode product = product("gloves");
        Stock before = stock(product);
        int orderCount = 20;
        ServiceProcess inventory = PLATFORM.service("inventory");

        List<String> firstHalf = placeOrders(product, orderCount / 2);
        List<String> secondHalf = whileCrashed(inventory, () -> {
            List<String> orders = placeOrders(product, orderCount / 2);
            assertThat(customer.get("/orders/" + orders.get(0)).required("status").asText()).isEqualTo("RESERVING_INVENTORY");
            return orders;
        });

        firstHalf.forEach(orderId -> awaitStatus(orderId, "CONFIRMED"));
        secondHalf.forEach(orderId -> awaitStatus(orderId, "CONFIRMED"));
        assertThat(stock(product)).isEqualTo(before.plus(-orderCount, orderCount));
    }

    @Test
    void createsMissedShipmentsWhenFulfillmentRestarts() {
        JsonNode product = product("drill");

        String orderId = whileCrashed(PLATFORM.service("fulfillment"), () -> {
            String order = placeOrder(product, 1);
            awaitStatus(order, "CONFIRMED");
            return order;
        });

        assertThat(awaitShipment(orderId)).isNotBlank();
        assertThat(shipmentsOf(orderId).required("totalItems").asInt()).isEqualTo(1);
    }

    /** Always starts the service again, so a failure here cannot break the other tests. */
    private static <T> T whileCrashed(ServiceProcess service, Supplier<T> action) {
        service.kill();
        try {
            return action.get();
        } finally {
            service.start().awaitReady();
        }
    }

    private static JsonNode product(String search) {
        JsonNode products = customer.get("/products?status=ACTIVE&search=" + search.replace(" ", "%20")).required("items");
        assertThat(products).as("products matching " + search).isNotEmpty();
        return products.get(0);
    }

    private static String placeOrder(JsonNode product, int quantity) {
        ApiClient.Result result = customer.createOrder(UUID.randomUUID().toString(), product.required("id").asText(), quantity);
        assertThat(result.status()).as(result.body().toString()).isEqualTo(201);
        return result.body().required("id").asText();
    }

    private static List<String> placeOrders(JsonNode product, int count) {
        return IntStream.range(0, count).mapToObj(index -> placeOrder(product, 1)).toList();
    }

    private static void awaitStatus(String orderId, String status) {
        await("order becomes " + status).atMost(EVENT_TIMEOUT).pollInterval(Duration.ofMillis(100)).untilAsserted(() ->
                assertThat(customer.get("/orders/" + orderId).required("status").asText()).isEqualTo(status));
    }

    private static Stock stock(JsonNode product) {
        JsonNode levels = manager.get("/inventory?size=100&search=" + product.required("sku").asText()).required("items");
        return StreamSupport.stream(levels.spliterator(), false)
                .map(level -> new Stock(level.required("available").asInt(), level.required("reserved").asInt()))
                .reduce(new Stock(0, 0), (total, level) -> total.plus(level.available(), level.reserved()));
    }

    private static void awaitStock(JsonNode product, Stock expected) {
        await("stock settles").atMost(EVENT_TIMEOUT).untilAsserted(() -> assertThat(stock(product)).isEqualTo(expected));
    }

    private static JsonNode shipmentsOf(String orderId) {
        String orderNumber = customer.get("/orders/" + orderId).required("orderNumber").asText();
        return operator.get("/shipments?search=" + orderNumber);
    }

    private static String awaitShipment(String orderId) {
        return await("shipment is created").atMost(EVENT_TIMEOUT)
                .until(() -> shipmentsOf(orderId).required("items"), items -> !items.isEmpty()).get(0).required("id").asText();
    }

    private static void moveShipment(String shipmentId, String status, String note) {
        Map<String, String> body = note == null ? Map.of("status", status) : Map.of("status", status, "note", note);
        ApiClient.Result result = operator.send("PATCH", "/shipments/" + shipmentId + "/status", body, Map.of());
        assertThat(result.status()).as(result.body().toString()).isEqualTo(200);
    }

    private static List<String> eventTypes(String orderId) {
        return StreamSupport.stream(customer.get("/orders/" + orderId + "/timeline").required("entries").spliterator(), false)
                .map(entry -> entry.required("eventType").asText()).toList();
    }
}
