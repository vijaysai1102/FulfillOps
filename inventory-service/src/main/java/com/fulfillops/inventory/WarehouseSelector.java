package com.fulfillops.inventory;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/** Picks one warehouse that can supply every line, preferring the one left with the most stock. */
final class WarehouseSelector {

    private WarehouseSelector() {
    }

    static Optional<UUID> select(List<StockLevel> stockLevels, Map<String, Integer> quantitiesBySku) {
        Map<UUID, List<StockLevel>> stockByWarehouse =
                stockLevels.stream().collect(Collectors.groupingBy(StockLevel::getWarehouseId));
        return stockByWarehouse.entrySet().stream()
                .filter(entry -> canSupply(entry.getValue(), quantitiesBySku))
                .max(Comparator.<Map.Entry<UUID, List<StockLevel>>>comparingInt(
                                entry -> smallestRemainder(entry.getValue(), quantitiesBySku))
                        .thenComparing(Map.Entry::getKey))
                .map(Map.Entry::getKey);
    }

    static String explainRejection(List<StockLevel> stockLevels, Map<String, Integer> quantitiesBySku) {
        for (Map.Entry<String, Integer> line : quantitiesBySku.entrySet()) {
            int total = stockLevels.stream().filter(stock -> stock.getSku().equals(line.getKey()))
                    .mapToInt(StockLevel::getAvailable).sum();
            if (total < line.getValue()) {
                return "Insufficient stock for " + line.getKey() + ": requested " + line.getValue()
                        + ", available " + total;
            }
        }
        return "No single warehouse can supply all items";
    }

    private static boolean canSupply(List<StockLevel> stockLevels, Map<String, Integer> quantitiesBySku) {
        return stockLevels.size() == quantitiesBySku.size()
                && smallestRemainder(stockLevels, quantitiesBySku) >= 0;
    }

    private static int smallestRemainder(List<StockLevel> stockLevels, Map<String, Integer> quantitiesBySku) {
        return stockLevels.stream().mapToInt(stock -> stock.getAvailable() - quantitiesBySku.get(stock.getSku()))
                .min().orElse(-1);
    }
}
