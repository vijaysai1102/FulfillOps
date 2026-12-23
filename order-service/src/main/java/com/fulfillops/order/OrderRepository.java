package com.fulfillops.order;

import jakarta.persistence.LockModeType;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface OrderRepository extends JpaRepository<CustomerOrder, UUID>, JpaSpecificationExecutor<CustomerOrder> {

    /** Serializes events, user actions and the watchdog for one order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM CustomerOrder o WHERE o.id = :id")
    Optional<CustomerOrder> lockById(UUID id);

    @Query(value = "SELECT nextval('order_number_seq')", nativeQuery = true)
    long nextOrderSequence();

    static Specification<CustomerOrder> matching(UUID customerId, String search, OrderStatus status, Instant from,
                                                 Instant to) {
        return (order, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (customerId != null) {
                predicates.add(builder.equal(order.get("customerId"), customerId));
            }
            if (search != null && !search.isBlank()) {
                String pattern = "%" + search.trim().toLowerCase().replace("\\", "\\\\").replace("%", "\\%")
                        .replace("_", "\\_") + "%";
                predicates.add(builder.or(builder.like(builder.lower(order.get("orderNumber")), pattern, '\\'),
                        builder.like(builder.lower(order.get("customerEmail")), pattern, '\\')));
            }
            if (status != null) {
                predicates.add(builder.equal(order.get("status"), status));
            }
            if (from != null) {
                predicates.add(builder.greaterThanOrEqualTo(order.get("createdAt"), from));
            }
            if (to != null) {
                predicates.add(builder.lessThan(order.get("createdAt"), to));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }
}
