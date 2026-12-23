package com.fulfillops.order;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderHistoryRepository extends JpaRepository<OrderHistoryEntry, Long> {

    List<OrderHistoryEntry> findByOrderIdOrderById(UUID orderId);
}
