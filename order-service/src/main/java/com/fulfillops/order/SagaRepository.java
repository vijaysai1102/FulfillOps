package com.fulfillops.order;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SagaRepository extends JpaRepository<SagaInstance, UUID> {

    @Query("SELECT s.orderId FROM SagaInstance s WHERE s.deadline < :now ORDER BY s.deadline")
    List<UUID> findOverdue(Instant now, Limit limit);
}
