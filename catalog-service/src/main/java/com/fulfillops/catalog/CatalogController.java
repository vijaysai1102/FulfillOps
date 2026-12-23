package com.fulfillops.catalog;

import com.fulfillops.catalog.CatalogDtos.CategoryRequest;
import com.fulfillops.catalog.CatalogDtos.CategoryResponse;
import com.fulfillops.catalog.CatalogDtos.CreateProductRequest;
import com.fulfillops.catalog.CatalogDtos.ProductResponse;
import com.fulfillops.catalog.CatalogDtos.UpdateProductRequest;
import com.fulfillops.common.error.ApiException;
import com.fulfillops.common.web.PageRequests;
import com.fulfillops.common.web.PageResponse;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class CatalogController {

    private static final Set<String> SORTABLE = Set.of("name", "sku", "price", "updatedAt");
    private static final int MAX_BATCH_SIZE = 100;

    private final ProductService productService;
    private final CategoryService categoryService;

    public CatalogController(ProductService productService, CategoryService categoryService) {
        this.productService = productService;
        this.categoryService = categoryService;
    }

    @GetMapping("/products")
    PageResponse<ProductResponse> search(@RequestParam(required = false) String search,
                                         @RequestParam(required = false) UUID categoryId,
                                         @RequestParam(required = false) ProductStatus status,
                                         @RequestParam(required = false) BigDecimal minPrice,
                                         @RequestParam(required = false) BigDecimal maxPrice,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size,
                                         @RequestParam(defaultValue = "name,asc") String sort) {
        return productService.search(new ProductSearch(search, categoryId, status, minPrice, maxPrice),
                PageRequests.of(page, size, sort, SORTABLE));
    }

    @GetMapping("/products/{id}")
    ProductResponse getProduct(@PathVariable UUID id) {
        return productService.getProduct(id);
    }

    @GetMapping("/products/batch")
    List<ProductResponse> getProducts(@RequestParam Set<UUID> ids) {
        if (ids.size() > MAX_BATCH_SIZE) {
            throw ApiException.badRequest("BATCH_TOO_LARGE", "At most " + MAX_BATCH_SIZE + " products per request");
        }
        return productService.findCurrent(ids);
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('product:write')")
    ProductResponse createProduct(@Valid @RequestBody CreateProductRequest request) {
        return productService.create(request);
    }

    @PutMapping("/products/{id}")
    @PreAuthorize("hasAuthority('product:write')")
    ProductResponse updateProduct(@PathVariable UUID id, @Valid @RequestBody UpdateProductRequest request) {
        return productService.update(id, request);
    }

    @GetMapping("/categories")
    List<CategoryResponse> categories() {
        return categoryService.list();
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('product:write')")
    CategoryResponse createCategory(@Valid @RequestBody CategoryRequest request) {
        return categoryService.create(request);
    }

    @PutMapping("/categories/{id}")
    @PreAuthorize("hasAuthority('product:write')")
    CategoryResponse updateCategory(@PathVariable UUID id, @Valid @RequestBody CategoryRequest request) {
        return categoryService.update(id, request);
    }

    @DeleteMapping("/categories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('product:write')")
    void deleteCategory(@PathVariable UUID id) {
        categoryService.delete(id);
    }
}
