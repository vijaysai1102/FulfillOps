package com.fulfillops.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.client.WebClient;
import org.testcontainers.containers.GenericContainer;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "logging.structured.format.console=", "fulfillops.rate-limit.auth-burst=3",
        "fulfillops.rate-limit.auth-requests-per-second=1",
        "resilience4j.bulkhead.configs.default.max-concurrent-calls=" + ApiGatewayIT.CONCURRENCY_LIMIT,
        "INVENTORY_URL=http://127.0.0.1:1"})
class ApiGatewayIT {

    static final int CONCURRENCY_LIMIT = 5;
    private static final int BURST_SIZE = 40;
    private static final long SLOW_RESPONSE_MILLIS = 500;

    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    private static final AtomicReference<String> RECEIVED_CORRELATION_ID = new AtomicReference<>();
    private static final HttpServer DOWNSTREAM = startDownstream();

    @Autowired
    private WebTestClient client;
    @LocalServerPort
    private int port;
    @MockitoBean
    private ReactiveJwtDecoder jwtDecoder;

    static {
        REDIS.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String downstreamUrl = "http://localhost:" + DOWNSTREAM.getAddress().getPort();
        registry.add("REDIS_PORT", () -> REDIS.getMappedPort(6379));
        List.of("IDENTITY_URL", "CATALOG_URL", "ORDER_URL", "FULFILLMENT_URL")
                .forEach(name -> registry.add(name, () -> downstreamUrl));
    }

    @AfterAll
    static void stopDownstream() {
        DOWNSTREAM.stop(0);
    }

    @BeforeEach
    void stubTokens() {
        when(jwtDecoder.decode(anyString())).thenReturn(Mono.error(new BadJwtException("invalid")));
        when(jwtDecoder.decode("customer")).thenReturn(Mono.just(token("order:create")));
        when(jwtDecoder.decode("admin")).thenReturn(Mono.just(token("system:read")));
    }

    @Test
    void routesAuthenticatedRequestAndForwardsCorrelationId() {
        client.get().uri("/api/v1/products").headers(headers -> headers.setBearerAuth("customer"))
                .header("X-Correlation-Id", "gateway-trace-1").exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Correlation-Id", "gateway-trace-1")
                .expectBody(String.class).isEqualTo("{\"path\":\"/api/v1/products\"}");
        assertThat(RECEIVED_CORRELATION_ID).hasValue("gateway-trace-1");
    }

    @Test
    void rejectsMissingAndInvalidTokens() {
        client.get().uri("/api/v1/products").exchange().expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.code").isEqualTo("UNAUTHENTICATED")
                .jsonPath("$.correlationId").isNotEmpty();
        client.get().uri("/api/v1/products").headers(headers -> headers.setBearerAuth("forged")).exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void reportsUnavailableService() {
        client.get().uri("/api/v1/inventory").headers(headers -> headers.setBearerAuth("customer")).exchange()
                .expectStatus().isEqualTo(503)
                .expectBody().jsonPath("$.code").isEqualTo("SERVICE_UNAVAILABLE");
    }

    @Test
    void burstAboveTheConcurrencyLimitDoesNotOpenTheCircuit() {
        List<Integer> statuses = Flux.range(0, BURST_SIZE).flatMap(request -> shipmentStatus("?slow"), BURST_SIZE)
                .collectList().block(Duration.ofSeconds(20));

        assertThat(statuses).contains(200, 503).containsOnly(200, 503);
        assertThat(shipmentStatus("").block(Duration.ofSeconds(5))).isEqualTo(200);
    }

    private Mono<Integer> shipmentStatus(String query) {
        return WebClient.create("http://localhost:" + port).get().uri("/api/v1/shipments" + query)
                .headers(headers -> headers.setBearerAuth("customer"))
                .exchangeToMono(response -> response.releaseBody().thenReturn(response.statusCode().value()));
    }

    @Test
    void reportsUnknownPath() {
        client.get().uri("/api/v1/unknown").headers(headers -> headers.setBearerAuth("customer")).exchange()
                .expectStatus().isNotFound().expectBody().jsonPath("$.code").isEqualTo("NOT_FOUND");
    }

    @Test
    void limitsAuthenticationAttempts() {
        List<Integer> statuses = java.util.stream.IntStream.range(0, 12)
                .mapToObj(attempt -> client.post().uri("/api/v1/auth/login").exchange()
                        .returnResult(String.class).getStatus().value()).toList();
        assertThat(statuses).contains(200, 429);
    }

    @Test
    void showsSystemHealthToAdministratorsOnly() {
        client.get().uri("/api/v1/system/health").headers(headers -> headers.setBearerAuth("customer")).exchange()
                .expectStatus().isForbidden();
        client.get().uri("/api/v1/system/health").headers(headers -> headers.setBearerAuth("admin")).exchange()
                .expectStatus().isOk().expectBody()
                .jsonPath("$.length()").isEqualTo(5)
                .jsonPath("$[?(@.service=='inventory-service')].status").isEqualTo("DOWN")
                .jsonPath("$[?(@.service=='order-service')].status").isEqualTo("UP");
    }

    private static Jwt token(String permission) {
        return Jwt.withTokenValue("token").header("alg", "RS256").subject("user-1").issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).claim("permissions", List.of(permission)).build();
    }

    private static HttpServer startDownstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", exchange -> {
                RECEIVED_CORRELATION_ID.set(exchange.getRequestHeaders().getFirst("X-Correlation-Id"));
                String path = exchange.getRequestURI().getPath();
                if ("slow".equals(exchange.getRequestURI().getQuery())) {
                    pause();
                }
                byte[] body = (path.startsWith("/actuator") ? "{\"status\":\"UP\"}" : "{\"path\":\"" + path + "\"}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.setExecutor(Executors.newCachedThreadPool());
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static void pause() {
        try {
            Thread.sleep(SLOW_RESPONSE_MILLIS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
