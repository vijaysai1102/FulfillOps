package com.fulfillops.identity;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("fulfillops.jwt")
public record JwtProperties(String issuer, Duration accessTokenTtl, Duration refreshTokenTtl, String privateKey) {
}
