package com.fulfillops.catalog;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class CatalogDtos {

    private CatalogDtos() {
    }

    public record CreateProductRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9-]{2,39}",
                    message = "must be 3 to 40 letters, digits or hyphens") String sku,
            @NotBlank @Size(max = 160) String name,
            @Size(max = 2000) String description,
            @NotNull UUID categoryId,
            @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal price,
            @NotNull ProductStatus status) {
    }

    public record UpdateProductRequest(
            @NotBlank @Size(max = 160) String name,
            @Size(max = 2000) String description,
            @NotNull UUID categoryId,
            @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal price,
            @NotNull ProductStatus status,
            @NotNull Long version) {
    }

    public record CategoryRequest(@NotBlank @Size(max = 80) String name, @Size(max = 300) String description) {
    }

    public record CategoryResponse(UUID id, String name, String description) {

        static CategoryResponse from(Category category) {
            return new CategoryResponse(category.getId(), category.getName(), category.getDescription());
        }
    }

    public record ProductResponse(UUID id, String sku, String name, String description, UUID categoryId,
                                  String categoryName, BigDecimal price, String currency, ProductStatus status,
                                  Instant updatedAt, Long version) {

        static ProductResponse from(Product product) {
            return new ProductResponse(product.getId(), product.getSku(), product.getName(), product.getDescription(),
                    product.getCategory().getId(), product.getCategory().getName(), product.getPrice(),
                    product.getCurrency(), product.getStatus(), product.getUpdatedAt(), product.getVersion());
        }
    }
}
