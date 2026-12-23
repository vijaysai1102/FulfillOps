package com.fulfillops.catalog;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Loads synthetic products once, into an empty catalog only. */
@Component
@ConditionalOnProperty(name = "fulfillops.demo-data.enabled", havingValue = "true")
public class DemoCatalogSeeder implements ApplicationRunner {

    private static final String SEED_FILE = "demo-products.csv";
    private static final int COLUMN_COUNT = 5;

    private final ProductRepository products;
    private final CategoryRepository categories;

    public DemoCatalogSeeder(ProductRepository products, CategoryRepository categories) {
        this.products = products;
        this.categories = categories;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments arguments) {
        if (products.count() > 0) {
            return;
        }
        Map<String, Category> categoriesByName = new HashMap<>();
        readSeedLines().stream().skip(1).map(line -> line.split(",", COLUMN_COUNT)).forEach(columns -> {
            Category category = categoriesByName.computeIfAbsent(columns[2],
                    name -> categories.save(new Category(name, "")));
            products.save(new Product(columns[0], columns[1], columns[4], category, new BigDecimal(columns[3]), "USD",
                    ProductStatus.ACTIVE));
        });
    }

    private static List<String> readSeedLines() {
        try {
            return new ClassPathResource(SEED_FILE).getContentAsString(StandardCharsets.UTF_8).lines()
                    .filter(line -> !line.isBlank()).toList();
        } catch (IOException exception) {
            throw new UncheckedIOException("Demo product file is unreadable", exception);
        }
    }
}
