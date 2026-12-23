package com.fulfillops.catalog;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "products")
public class Product {

    @Id
    private UUID id;
    private String sku;
    private String name;
    private String description;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id")
    private Category category;
    private BigDecimal price;
    @JdbcTypeCode(SqlTypes.CHAR)
    private String currency;
    @Enumerated(EnumType.STRING)
    private ProductStatus status;
    private Instant createdAt;
    private Instant updatedAt;
    @Version
    private Long version;

    protected Product() {
    }

    public Product(String sku, String name, String description, Category category, BigDecimal price,
                   String currency, ProductStatus status) {
        this.id = UUID.randomUUID();
        this.sku = sku.trim().toUpperCase();
        this.currency = currency;
        this.createdAt = Instant.now();
        update(name, description, category, price, status);
    }

    /** The SKU is immutable because inventory and past orders refer to it. */
    public final void update(String newName, String newDescription, Category newCategory, BigDecimal newPrice,
                             ProductStatus newStatus) {
        name = newName.trim();
        description = newDescription == null ? "" : newDescription.trim();
        category = newCategory;
        price = newPrice;
        status = newStatus;
        updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public Category getCategory() {
        return category;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public String getCurrency() {
        return currency;
    }

    public ProductStatus getStatus() {
        return status;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }
}
