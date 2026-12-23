package com.fulfillops.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
public class SystemHealthController {

    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(2);
    private static final long NANOS_PER_MILLI = 1_000_000L;

    private final WebClient webClient;
    private final GatewayProperties properties;

    public SystemHealthController(WebClient.Builder webClientBuilder, GatewayProperties properties) {
        this.webClient = webClientBuilder.build();
        this.properties = properties;
    }

    @GetMapping("/api/v1/system/health")
    Mono<List<ServiceHealth>> systemHealth() {
        return Flux.fromIterable(properties.services().entrySet())
                .flatMap(entry -> probe(entry.getKey(), entry.getValue()))
                .sort(Comparator.comparing(ServiceHealth::service))
                .collectList();
    }

    private Mono<ServiceHealth> probe(String service, URI baseUri) {
        long startedAt = System.nanoTime();
        return webClient.get().uri(baseUri.resolve("/actuator/health"))
                .exchangeToMono(response -> response.bodyToMono(JsonNode.class))
                .map(body -> body.path("status").asText("UNKNOWN"))
                .timeout(PROBE_TIMEOUT)
                .onErrorReturn("DOWN")
                .map(status -> new ServiceHealth(service, status,
                        (System.nanoTime() - startedAt) / NANOS_PER_MILLI));
    }

    record ServiceHealth(String service, String status, long responseTimeMs) {
    }
}
