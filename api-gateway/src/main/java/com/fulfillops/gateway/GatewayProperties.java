package com.fulfillops.gateway;

import java.net.URI;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("fulfillops")
public record GatewayProperties(RateLimit rateLimit, Map<String, URI> services) {

    public record RateLimit(int requestsPerSecond, int burst, int authRequestsPerSecond, int authBurst) {
    }
}
