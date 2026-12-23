package com.fulfillops.inventory;

import com.fulfillops.common.event.EventPublisher;
import com.fulfillops.common.event.EventTypes;
import com.fulfillops.common.event.Topics;
import com.fulfillops.inventory.InventoryEvents.LowStockDetected;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** The only place that changes quantities, so every change leaves a movement and low stock is always noticed. */
@Component
public class StockLedger {

    private final InventoryMovementRepository movements;
    private final EventPublisher eventPublisher;

    public StockLedger(InventoryMovementRepository movements, EventPublisher eventPublisher) {
        this.movements = movements;
        this.eventPublisher = eventPublisher;
    }

    /** The caller must hold the row lock on {@code stock}. */
    public void apply(StockLevel stock, StockChange change) {
        boolean wasLow = stock.isLow();
        stock.apply(change.availableDelta(), change.reservedDelta());
        movements.save(new InventoryMovement(stock, change.type(), change.availableDelta(), change.reservedDelta(),
                change.referenceId(), change.reason(), change.actor()));
        if (!wasLow && stock.isLow()) {
            eventPublisher.publish(Topics.INVENTORY_ALERTS, EventTypes.LOW_STOCK_DETECTED, stock.getSku(),
                    new LowStockDetected(stock.getSku(), stock.getWarehouseId(), stock.getAvailable(),
                            stock.getReorderThreshold()));
        }
    }

    public record StockChange(InventoryMovement.Type type, int availableDelta, int reservedDelta, UUID referenceId,
                              String reason, String actor) {
    }
}
