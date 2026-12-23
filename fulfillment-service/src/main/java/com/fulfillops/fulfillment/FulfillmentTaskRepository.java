package com.fulfillops.fulfillment;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FulfillmentTaskRepository extends JpaRepository<FulfillmentTask, UUID> {

    boolean existsByOrderId(UUID orderId);
}
