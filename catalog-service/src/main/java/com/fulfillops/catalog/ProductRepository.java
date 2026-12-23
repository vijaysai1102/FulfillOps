package com.fulfillops.catalog;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.domain.Specification;

public interface ProductRepository extends JpaRepository<Product, UUID>, JpaSpecificationExecutor<Product> {

    boolean existsBySku(String sku);

    boolean existsByCategoryId(UUID categoryId);

    @EntityGraph(attributePaths = "category")
    Optional<Product> findWithCategoryById(UUID id);

    @EntityGraph(attributePaths = "category")
    List<Product> findByIdIn(Collection<UUID> ids);

    @Override
    @EntityGraph(attributePaths = "category")
    Page<Product> findAll(Specification<Product> specification, Pageable pageable);

    /** Builds only the predicates that are needed, so PostgreSQL can choose the matching index. */
    static Specification<Product> matching(String search, UUID categoryId, ProductStatus status, BigDecimal minPrice,
                                           BigDecimal maxPrice) {
        return (product, query, builder) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new java.util.ArrayList<>();
            if (search != null && !search.isBlank()) {
                // This expression must stay identical to the one in idx_products_search.
                var searchable = builder.lower(builder.concat(
                        builder.concat(product.get("sku"), builder.literal(" ")), product.get("name")));
                predicates.add(builder.like(searchable, "%" + escapeLike(search.trim().toLowerCase()) + "%", '\\'));
            }
            if (categoryId != null) {
                predicates.add(builder.equal(product.get("category").get("id"), categoryId));
            }
            if (status != null) {
                predicates.add(builder.equal(product.get("status"), status));
            }
            if (minPrice != null) {
                predicates.add(builder.greaterThanOrEqualTo(product.get("price"), minPrice));
            }
            if (maxPrice != null) {
                predicates.add(builder.lessThanOrEqualTo(product.get("price"), maxPrice));
            }
            return builder.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
