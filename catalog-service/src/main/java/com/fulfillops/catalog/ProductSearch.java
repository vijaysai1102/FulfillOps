package com.fulfillops.catalog;

import java.math.BigDecimal;
import java.util.UUID;

public record ProductSearch(String search, UUID categoryId, ProductStatus status, BigDecimal minPrice,
                            BigDecimal maxPrice) {
}
