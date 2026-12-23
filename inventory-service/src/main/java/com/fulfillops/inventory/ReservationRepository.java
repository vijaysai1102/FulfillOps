package com.fulfillops.inventory;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ReservationRepository extends JpaRepository<Reservation, UUID> {

    Optional<Reservation> findByReferenceId(UUID referenceId);

    @Query("SELECT r FROM Reservation r WHERE :status IS NULL OR r.status = :status")
    Page<Reservation> search(Reservation.Status status, Pageable pageable);

    @Query("SELECT r.referenceId FROM Reservation r WHERE r.status = com.fulfillops.inventory.Reservation$Status.HELD "
            + "AND r.expiresAt < :now ORDER BY r.expiresAt")
    List<UUID> findExpiredReferences(Instant now, Limit limit);

    long countByStatus(Reservation.Status status);
}
