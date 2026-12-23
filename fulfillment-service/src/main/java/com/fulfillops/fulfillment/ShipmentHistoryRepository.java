package com.fulfillops.fulfillment;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ShipmentHistoryRepository extends JpaRepository<ShipmentHistoryEntry, Long> {

    List<ShipmentHistoryEntry> findByShipmentIdOrderById(UUID shipmentId);
}
