package com.fulfillops.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WarehouseSelectorTest {

    private static final UUID EAST = UUID.randomUUID();
    private static final UUID WEST = UUID.randomUUID();

    @Test
    void prefersWarehouseWithMostRemainingStock() {
        assertThat(WarehouseSelector.select(List.of(stock("A", EAST, 10), stock("A", WEST, 50)), Map.of("A", 5)))
                .contains(WEST);
    }

    @Test
    void requiresOneWarehouseToCarryEveryLine() {
        List<StockLevel> stock = List.of(stock("A", EAST, 10), stock("B", WEST, 10));
        Map<String, Integer> request = Map.of("A", 1, "B", 1);

        assertThat(WarehouseSelector.select(stock, request)).isEmpty();
        assertThat(WarehouseSelector.explainRejection(stock, request)).isEqualTo("No single warehouse can supply all items");
    }

    @Test
    void acceptsExactQuantityAndRejectsOneMore() {
        List<StockLevel> stock = List.of(stock("A", EAST, 10));
        assertThat(WarehouseSelector.select(stock, Map.of("A", 10))).contains(EAST);
        assertThat(WarehouseSelector.select(stock, Map.of("A", 11))).isEmpty();
        assertThat(WarehouseSelector.explainRejection(stock, Map.of("A", 11)))
                .isEqualTo("Insufficient stock for A: requested 11, available 10");
    }

    @Test
    void stockLevelRefusesNegativeQuantitiesWithoutPartialChange() {
        StockLevel stock = stock("A", EAST, 3);
        assertThatThrownBy(() -> stock.apply(-4, 4)).isInstanceOf(InsufficientStockException.class);
        assertThatThrownBy(() -> stock.apply(1, -1)).isInstanceOf(InsufficientStockException.class);
        assertThat(stock.getAvailable()).isEqualTo(3);
        assertThat(stock.getReserved()).isZero();
    }

    private static StockLevel stock(String sku, UUID warehouseId, int available) {
        StockLevel stock = new StockLevel(sku, warehouseId, 0);
        stock.apply(available, 0);
        return stock;
    }
}
