package com.fulfillops.order;

import com.fulfillops.common.error.ApiException;
import com.fulfillops.common.web.CorrelationId;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Reads current prices. There is deliberately no stale-price fallback: when the catalog is unreachable the order is
 * refused with 503 and can be repeated with the same idempotency key.
 */
@Component
public class CatalogClient {

    private static final Logger log = LoggerFactory.getLogger(CatalogClient.class);

    private final RestClient restClient;

    public CatalogClient(RestClient.Builder builder, @Value("${fulfillops.catalog.base-url}") String baseUrl,
                         @Value("${fulfillops.catalog.connect-timeout}") Duration connectTimeout,
                         @Value("${fulfillops.catalog.read-timeout}") Duration readTimeout) {
        this.restClient = builder.baseUrl(baseUrl)
                .requestFactory(ClientHttpRequestFactoryBuilder.jdk().build(ClientHttpRequestFactorySettings.defaults()
                        .withConnectTimeout(connectTimeout).withReadTimeout(readTimeout)))
                .build();
    }

    @Retry(name = "catalog", fallbackMethod = "catalogUnavailable")
    @CircuitBreaker(name = "catalog")
    public List<CatalogProduct> findProducts(Set<UUID> productIds, String accessToken) {
        String ids = productIds.stream().map(UUID::toString).collect(Collectors.joining(","));
        return restClient.get()
                .uri(uri -> uri.path("/api/v1/products/batch").queryParam("ids", ids).build())
                .headers(headers -> {
                    headers.setBearerAuth(accessToken);
                    headers.set(CorrelationId.HEADER, CorrelationId.currentOrGenerate());
                })
                .retrieve()
                .onStatus(HttpStatusCode::is4xxClientError, (request, response) -> {
                    throw ApiException.unavailable("CATALOG_REJECTED_REQUEST",
                            "The catalog refused the product lookup with status " + response.getStatusCode().value());
                })
                .body(new ParameterizedTypeReference<>() { });
    }

    @SuppressWarnings("unused") // Called by Resilience4j through reflection.
    private List<CatalogProduct> catalogUnavailable(Set<UUID> productIds, String accessToken, Exception failure) {
        if (failure instanceof ApiException apiException) {
            throw apiException;
        }
        log.warn("Catalog lookup failed: {}", failure.toString());
        throw ApiException.unavailable("CATALOG_UNAVAILABLE",
                "Product prices cannot be checked right now. Try again shortly");
    }

    public record CatalogProduct(UUID id, String sku, String name, BigDecimal price, String currency, String status) {

        boolean isOrderable() {
            return "ACTIVE".equals(status);
        }
    }
}
