package com.fulfillops.order;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class OrderStatusTest {

    private static final Set<String> EXPECTED_TRANSITIONS = Set.of(
            "PENDING>RESERVING_INVENTORY",
            "RESERVING_INVENTORY>CONFIRMED", "RESERVING_INVENTORY>FAILED", "RESERVING_INVENTORY>CANCELLATION_PENDING",
            "CONFIRMED>PROCESSING", "CONFIRMED>FAILED", "CONFIRMED>CANCELLATION_PENDING",
            "PROCESSING>SHIPPED", "PROCESSING>FAILED", "PROCESSING>CANCELLATION_PENDING",
            "SHIPPED>DELIVERED",
            "CANCELLATION_PENDING>CANCELLED", "CANCELLATION_PENDING>SHIPPED");

    /** Checks all 81 pairs, so an accidentally added transition fails as well. */
    @ParameterizedTest
    @EnumSource(OrderStatus.class)
    void allowsOnlyDocumentedTransitions(OrderStatus from) {
        for (OrderStatus to : OrderStatus.values()) {
            assertThat(from.canMoveTo(to)).as("%s to %s", from, to)
                    .isEqualTo(EXPECTED_TRANSITIONS.contains(from + ">" + to));
        }
    }
}
