package com.fulfillops.inventory;

import com.fulfillops.inventory.InventoryDtos.AdjustmentRequest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Loads synthetic warehouses and opening stock once. Quantities go through the ledger like any other change. */
@Component
@ConditionalOnProperty(name = "fulfillops.demo-data.enabled", havingValue = "true")
public class DemoInventorySeeder implements ApplicationRunner {

    private static final String SEED_FILE = "demo-stock.csv";

    private final WarehouseRepository warehouses;
    private final StockLevelRepository stockLevels;
    private final InventoryService inventoryService;

    public DemoInventorySeeder(WarehouseRepository warehouses, StockLevelRepository stockLevels,
                               InventoryService inventoryService) {
        this.warehouses = warehouses;
        this.stockLevels = stockLevels;
        this.inventoryService = inventoryService;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments arguments) {
        if (warehouses.count() > 0) {
            return;
        }
        Map<String, Warehouse> warehousesByCode = warehouses.saveAllAndFlush(List.of(
                        new Warehouse("NJ-EDISON", "Edison Distribution Center", "Edison", "New Jersey"),
                        new Warehouse("TX-DALLAS", "Dallas Fulfillment Hub", "Dallas", "Texas"),
                        new Warehouse("NV-RENO", "Reno Regional Warehouse", "Reno", "Nevada")))
                .stream().collect(Collectors.toMap(Warehouse::getCode, Function.identity()));
        readSeedLines().stream().skip(1).map(line -> line.split(",")).forEach(columns -> {
            Warehouse warehouse = warehousesByCode.get(columns[1]);
            stockLevels.saveAndFlush(new StockLevel(columns[0], warehouse.getId(), Integer.parseInt(columns[3])));
            inventoryService.adjust(new AdjustmentRequest(columns[0], warehouse.getId(), Integer.parseInt(columns[2]),
                    "Opening stock"), "demo-seed");
        });
    }

    private static List<String> readSeedLines() {
        try {
            return new ClassPathResource(SEED_FILE).getContentAsString(StandardCharsets.UTF_8).lines()
                    .filter(line -> !line.isBlank()).toList();
        } catch (IOException exception) {
            throw new UncheckedIOException("Demo stock file is unreadable", exception);
        }
    }
}
