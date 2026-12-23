package com.fulfillops.gateway;

import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Runs ahead of Spring Boot's default handler, which has order -1. */
@Component
@Order(-2)
public class GatewayExceptionHandler implements ErrorWebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayExceptionHandler.class);

    private final GatewayErrorWriter errorWriter;

    public GatewayExceptionHandler(GatewayErrorWriter errorWriter) {
        this.errorWriter = errorWriter;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable failure) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(failure);
        }
        HttpStatusCode status = resolveStatus(failure);
        if (status.is5xxServerError()) {
            log.warn("Request {} failed at the gateway: {}", exchange.getRequest().getPath(), failure.toString());
        }
        return switch (status.value()) {
            case 404 -> errorWriter.write(exchange, status, "NOT_FOUND", "No API exists at this path");
            case 429 -> errorWriter.write(exchange, status, "RATE_LIMITED", "Too many requests. Try again shortly");
            case 503 -> errorWriter.write(exchange, status, "SERVICE_UNAVAILABLE",
                    "The service is temporarily unavailable");
            case 504 -> errorWriter.write(exchange, status, "SERVICE_TIMEOUT", "The service took too long to respond");
            default -> errorWriter.write(exchange, status, "GATEWAY_ERROR", "The request could not be completed");
        };
    }

    private static HttpStatusCode resolveStatus(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException || cause instanceof UnknownHostException
                    || cause instanceof CallNotPermittedException || cause instanceof BulkheadFullException) {
                return HttpStatus.SERVICE_UNAVAILABLE;
            }
            if (cause instanceof TimeoutException) {
                return HttpStatus.GATEWAY_TIMEOUT;
            }
        }
        return failure instanceof ResponseStatusException statusException
                ? statusException.getStatusCode() : HttpStatus.INTERNAL_SERVER_ERROR;
    }
}
