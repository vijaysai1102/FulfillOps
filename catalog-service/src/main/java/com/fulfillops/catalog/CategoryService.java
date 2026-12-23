package com.fulfillops.catalog;

import com.fulfillops.catalog.CatalogDtos.CategoryRequest;
import com.fulfillops.catalog.CatalogDtos.CategoryResponse;
import com.fulfillops.common.error.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryService {

    private final CategoryRepository categories;
    private final ProductRepository products;
    private final CatalogCache cache;

    public CategoryService(CategoryRepository categories, ProductRepository products, CatalogCache cache) {
        this.categories = categories;
        this.products = products;
        this.cache = cache;
    }

    @Transactional(readOnly = true)
    public List<CategoryResponse> list() {
        return categories.findAllByOrderByName().stream().map(CategoryResponse::from).toList();
    }

    @Transactional
    public CategoryResponse create(CategoryRequest request) {
        if (categories.existsByNameIgnoreCase(request.name().trim())) {
            throw nameInUse(request.name());
        }
        return CategoryResponse.from(categories.save(new Category(request.name(), request.description())));
    }

    @Transactional
    public CategoryResponse update(UUID categoryId, CategoryRequest request) {
        if (categories.existsByNameIgnoreCaseAndIdNot(request.name().trim(), categoryId)) {
            throw nameInUse(request.name());
        }
        Category category = find(categoryId);
        category.update(request.name(), request.description());
        // Cached products contain the category name.
        cache.invalidateAfterCommit();
        return CategoryResponse.from(category);
    }

    @Transactional
    public void delete(UUID categoryId) {
        Category category = find(categoryId);
        if (products.existsByCategoryId(categoryId)) {
            throw ApiException.conflict("CATEGORY_IN_USE", "Move the products to another category first");
        }
        categories.delete(category);
    }

    private Category find(UUID categoryId) {
        return categories.findById(categoryId).orElseThrow(() -> ApiException.notFound("Category", categoryId));
    }

    private static ApiException nameInUse(String name) {
        return ApiException.conflict("CATEGORY_NAME_IN_USE", "Category " + name.trim() + " already exists");
    }
}
