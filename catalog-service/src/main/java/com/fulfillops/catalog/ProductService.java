package com.fulfillops.catalog;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fulfillops.catalog.CatalogDtos.CreateProductRequest;
import com.fulfillops.catalog.CatalogDtos.ProductResponse;
import com.fulfillops.catalog.CatalogDtos.UpdateProductRequest;
import com.fulfillops.common.error.ApiException;
import com.fulfillops.common.web.PageResponse;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductService {

    private static final String CURRENCY = "USD";

    private final ProductRepository products;
    private final CategoryRepository categories;
    private final CatalogCache cache;

    public ProductService(ProductRepository products, CategoryRepository categories, CatalogCache cache) {
        this.products = products;
        this.categories = categories;
        this.cache = cache;
    }

    public ProductResponse getProduct(UUID productId) {
        return cache.getOrLoad("product:" + productId, new TypeReference<>() { }, () -> loadProduct(productId));
    }

    public PageResponse<ProductResponse> search(ProductSearch criteria, Pageable pageable) {
        String key = "search:" + criteria + ":" + pageable;
        return cache.getOrLoad(key, new TypeReference<>() { }, () -> PageResponse.from(
                products.findAll(ProductRepository.matching(criteria.search(), criteria.categoryId(),
                        criteria.status(), criteria.minPrice(), criteria.maxPrice()), pageable),
                ProductResponse::from));
    }

    /** Prices for order creation always come from the database, never from the cache. */
    public List<ProductResponse> findCurrent(Set<UUID> productIds) {
        return products.findByIdIn(productIds).stream().map(ProductResponse::from).toList();
    }

    @Transactional
    public ProductResponse create(CreateProductRequest request) {
        String sku = request.sku().trim().toUpperCase();
        if (products.existsBySku(sku)) {
            throw ApiException.conflict("SKU_IN_USE", "SKU " + sku + " already exists");
        }
        Product product = products.saveAndFlush(new Product(sku, request.name(), request.description(),
                findCategory(request.categoryId()), request.price(), CURRENCY, request.status()));
        cache.invalidateAfterCommit();
        return ProductResponse.from(product);
    }

    @Transactional
    public ProductResponse update(UUID productId, UpdateProductRequest request) {
        Product product = products.findWithCategoryById(productId)
                .orElseThrow(() -> ApiException.notFound("Product", productId));
        if (!product.getVersion().equals(request.version())) {
            throw new ObjectOptimisticLockingFailureException(Product.class, productId);
        }
        product.update(request.name(), request.description(), findCategory(request.categoryId()), request.price(),
                request.status());
        products.saveAndFlush(product);
        cache.invalidateAfterCommit();
        return ProductResponse.from(product);
    }

    private ProductResponse loadProduct(UUID productId) {
        return products.findWithCategoryById(productId).map(ProductResponse::from)
                .orElseThrow(() -> ApiException.notFound("Product", productId));
    }

    private Category findCategory(UUID categoryId) {
        return categories.findById(categoryId).orElseThrow(() ->
                ApiException.badRequest("UNKNOWN_CATEGORY", "Category " + categoryId + " does not exist"));
    }
}
