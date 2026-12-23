package com.fulfillops.gateway;

import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/** Assigns the correlation ID before authentication so that rejected requests can be traced as well. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdWebFilter implements WebFilter {

    static final String HEADER = "X-Correlation-Id";
    static final String ATTRIBUTE = CorrelationIdWebFilter.class.getName();
    private static final Logger log = LoggerFactory.getLogger(CorrelationIdWebFilter.class);
    private static final Pattern SAFE_VALUE = Pattern.compile("[A-Za-z0-9_-]{8,64}");
    private static final long NANOS_PER_MILLI = 1_000_000L;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String correlationId = acceptOrGenerate(exchange.getRequest().getHeaders().getFirst(HEADER));
        long startedAt = System.nanoTime();
        ServerWebExchange tracedExchange = exchange.mutate()
                .request(request -> request.headers(headers -> headers.set(HEADER, correlationId))).build();
        tracedExchange.getAttributes().put(ATTRIBUTE, correlationId);
        tracedExchange.getResponse().getHeaders().set(HEADER, correlationId);
        tracedExchange.getResponse().beforeCommit(() -> {
            logRequest(tracedExchange, correlationId, startedAt);
            return Mono.empty();
        });
        return chain.filter(tracedExchange);
    }

    private static String acceptOrGenerate(String candidate) {
        return candidate != null && SAFE_VALUE.matcher(candidate).matches() ? candidate : UUID.randomUUID().toString();
    }

    private static void logRequest(ServerWebExchange exchange, String correlationId, long startedAt) {
        String path = exchange.getRequest().getPath().value();
        if (path.startsWith("/actuator")) {
            return;
        }
        HttpStatusCode status = exchange.getResponse().getStatusCode();
        try (MDC.MDCCloseable ignored = MDC.putCloseable("correlationId", correlationId)) {
            log.info("{} {} -> {} in {} ms", exchange.getRequest().getMethod(), path,
                    status == null ? "200" : status.value(), (System.nanoTime() - startedAt) / NANOS_PER_MILLI);
        }
    }
}
