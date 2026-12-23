package com.fulfillops.catalog;

import static com.fulfillops.common.test.TestUsers.userWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fulfillops.common.test.PostgresIntegrationTest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;

@SpringBootTest(properties = "fulfillops.demo-data.enabled=true")
@AutoConfigureMockMvc
class CatalogIT extends PostgresIntegrationTest {

    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    private static final String WRITE = "product:write";

    static {
        REDIS.start();
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Test
    void createsProductWithNormalizedSkuAndRejectsDuplicate() throws Exception {
        Map<String, Object> request = productRequest();
        request.put("sku", ((String) request.get("sku")).toLowerCase());

        send(post("/api/v1/products"), request).andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value(((String) request.get("sku")).toUpperCase()));
        send(post("/api/v1/products"), request).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SKU_IN_USE"));
    }

    @Test
    void validatesProductFields() throws Exception {
        Map<String, Object> request = productRequest();
        request.put("price", 0);
        request.put("sku", "!");
        send(post("/api/v1/products"), request).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.price").exists())
                .andExpect(jsonPath("$.fieldErrors.sku").exists());

        Map<String, Object> unknownCategory = productRequest();
        unknownCategory.put("categoryId", UUID.randomUUID());
        send(post("/api/v1/products"), unknownCategory).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_CATEGORY"));
    }

    @Test
    void servesRepeatedReadsFromCacheAndInvalidatesOnUpdate() throws Exception {
        JsonNode product = createProduct();
        String id = product.get("id").asText();
        fetch(id).andExpect(jsonPath("$.price").value(19.99));

        // Changing the row behind the service's back proves that the next read comes from Redis.
        jdbcTemplate.update("UPDATE products SET price = 55 WHERE id = ?", UUID.fromString(id));
        fetch(id).andExpect(jsonPath("$.price").value(19.99));

        send(put("/api/v1/products/{id}", id), updateRequest(product, 29.5, 0)).andExpect(status().isOk());
        fetch(id).andExpect(jsonPath("$.price").value(29.5));
    }

    @Test
    void invalidatesCachedSearchResultsWhenProductChanges() throws Exception {
        JsonNode product = createProduct();
        String sku = product.get("sku").asText();
        search("search", sku).andExpect(jsonPath("$.items[0].name").value("Test Product"));

        Map<String, Object> update = updateRequest(product, 19.99, 0);
        update.put("name", "Renamed Product");
        send(put("/api/v1/products/{id}", product.get("id").asText()), update).andExpect(status().isOk());

        search("search", sku).andExpect(jsonPath("$.items[0].name").value("Renamed Product"));
    }

    @Test
    void rejectsUpdateBasedOnStaleVersion() throws Exception {
        JsonNode product = createProduct();
        String id = product.get("id").asText();
        send(put("/api/v1/products/{id}", id), updateRequest(product, 21, 0)).andExpect(status().isOk());
        send(put("/api/v1/products/{id}", id), updateRequest(product, 22, 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_UPDATE"));
    }

    @Test
    void searchesBySkuOrNameAndTreatsWildcardsLiterally() throws Exception {
        search("search", "barcode").andExpect(jsonPath("$.items[0].sku").value("ELC-SCAN-01"));
        search("search", "elc-scan").andExpect(jsonPath("$.totalItems").value(1));
        search("search", "%").andExpect(jsonPath("$.totalItems").value(0));
    }

    @Test
    void filtersAndPaginates() throws Exception {
        String categoryId = jdbcTemplate.queryForObject("SELECT id FROM categories WHERE name = 'Safety'", String.class);
        search("categoryId", categoryId, "size", "4", "sort", "price,desc")
                .andExpect(jsonPath("$.items.length()").value(4))
                .andExpect(jsonPath("$.totalItems").value(6))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items[0].sku").value("SAF-FAID-05"))
                .andExpect(jsonPath("$.items[*].categoryName", everyItem(is("Safety"))));
        search("categoryId", categoryId, "size", "4", "page", "1").andExpect(jsonPath("$.items.length()").value(2));
        search("minPrice", "700").andExpect(jsonPath("$.items[0].sku").value("ELC-TABL-03"));
        search("size", "500").andExpect(status().isBadRequest());
        search("sort", "version").andExpect(status().isBadRequest());
    }

    @Test
    void returnsProductsInBatch() throws Exception {
        String id = createProduct().get("id").asText();
        mockMvc.perform(get("/api/v1/products/batch").param("ids", id, UUID.randomUUID().toString()).with(userWith()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void managesCategories() throws Exception {
        String name = "Category " + UUID.randomUUID();
        JsonNode category = read(send(post("/api/v1/categories"), Map.of("name", name))
                .andExpect(status().isCreated()));
        send(post("/api/v1/categories"), Map.of("name", name.toUpperCase())).andExpect(status().isConflict());
        send(put("/api/v1/categories/{id}", category.get("id").asText()), Map.of("name", name + " B"))
                .andExpect(jsonPath("$.name").value(name + " B"));
        mockMvc.perform(delete("/api/v1/categories/{id}", category.get("id").asText()).with(userWith(WRITE)))
                .andExpect(status().isNoContent());
    }

    @Test
    void refusesToDeleteCategoryWithProducts() throws Exception {
        String categoryId = createProduct().get("categoryId").asText();
        mockMvc.perform(delete("/api/v1/categories/{id}", categoryId).with(userWith(WRITE)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATEGORY_IN_USE"));
    }

    @Test
    void enforcesAuthorization() throws Exception {
        mockMvc.perform(get("/api/v1/products")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/products").with(userWith("order:create"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(productRequest()))).andExpect(status().isForbidden());
    }

    @Test
    void searchQueryCanUseTheTrigramIndex() {
        List<String> plan = jdbcTemplate.execute((org.springframework.jdbc.core.ConnectionCallback<List<String>>)
                connection -> {
                    try (var statement = connection.createStatement()) {
                        statement.execute("SET enable_seqscan = off");
                        var rows = statement.executeQuery("EXPLAIN SELECT * FROM products "
                                + "WHERE lower(sku || ' ' || name) LIKE '%barcode%'");
                        List<String> lines = new java.util.ArrayList<>();
                        while (rows.next()) {
                            lines.add(rows.getString(1));
                        }
                        statement.execute("RESET enable_seqscan");
                        return lines;
                    }
                });
        assertThat(String.join("\n", plan)).contains("idx_products_search");
    }

    private JsonNode createProduct() throws Exception {
        return read(send(post("/api/v1/products"), productRequest()).andExpect(status().isCreated()));
    }

    private Map<String, Object> productRequest() {
        String categoryId = jdbcTemplate.queryForObject(
                "SELECT id FROM categories WHERE name = 'Packaging'", String.class);
        return new HashMap<>(Map.of("sku", "TST-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(),
                "name", "Test Product", "categoryId", categoryId, "price", 19.99, "status", "ACTIVE"));
    }

    private static Map<String, Object> updateRequest(JsonNode product, double price, long version) {
        return new HashMap<>(Map.of("name", product.get("name").asText(), "categoryId",
                product.get("categoryId").asText(), "price", price, "status", "ACTIVE", "version", version));
    }

    private ResultActions fetch(String id) throws Exception {
        return mockMvc.perform(get("/api/v1/products/{id}", id).with(userWith())).andExpect(status().isOk());
    }

    private ResultActions search(String... parameters) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/products").with(userWith());
        for (int index = 0; index < parameters.length; index += 2) {
            request.param(parameters[index], parameters[index + 1]);
        }
        return mockMvc.perform(request);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mockMvc.perform(request.with(userWith(WRITE)).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private JsonNode read(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
