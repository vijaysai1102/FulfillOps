package com.fulfillops.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fulfillops.common.error.ApiException;
import com.fulfillops.order.CatalogClient.CatalogProduct;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CustomerOrderTest {

    private static final ShippingAddress ADDRESS =
            new ShippingAddress("Sam", "1 Main St", "Austin", "Texas", "73301", "US");

    @Test
    void calculatesTotalWithoutRoundingErrors() {
        CustomerOrder order = order(item("0.10", 3), item("19.99", 2));
        assertThat(order.getTotalAmount()).isEqualByComparingTo("40.28");
    }

    @Test
    void refusesEmptyOrder() {
        assertThatThrownBy(CustomerOrderTest::order).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesInvalidTransitionAndKeepsStatus() {
        CustomerOrder order = order(item("1.00", 1));
        assertThatThrownBy(() -> order.moveTo(OrderStatus.SHIPPED)).isInstanceOf(InvalidOrderTransitionException.class);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void simulatedPaymentFollowsTheOrder() {
        CustomerOrder order = order(item("1.00", 1));
        order.moveTo(OrderStatus.RESERVING_INVENTORY);
        order.moveTo(OrderStatus.CONFIRMED);
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.AUTHORIZED);
        order.moveTo(OrderStatus.FAILED);
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.VOIDED);
    }

    @Test
    void refusesMissingAndInactiveProducts() {
        UUID productId = UUID.randomUUID();
        CatalogProduct inactive = new CatalogProduct(productId, "SKU-1", "Old", BigDecimal.TEN, "USD", "INACTIVE");
        assertThatThrownBy(() -> OrderService.priceItems(Map.of(productId, 1), List.of(inactive)))
                .isInstanceOf(ApiException.class).hasMessageContaining("SKU-1");
        assertThatThrownBy(() -> OrderService.priceItems(Map.of(productId, 1), List.of()))
                .isInstanceOf(ApiException.class);
    }

    private static OrderItem item(String price, int quantity) {
        return new OrderItem(UUID.randomUUID(), "SKU", "Item", new BigDecimal(price), quantity);
    }

    private static CustomerOrder order(OrderItem... items) {
        return new CustomerOrder(UUID.randomUUID(), "FO-1", UUID.randomUUID(), "a@test.example", "USD", ADDRESS,
                List.of(items), "correlation");
    }
}
