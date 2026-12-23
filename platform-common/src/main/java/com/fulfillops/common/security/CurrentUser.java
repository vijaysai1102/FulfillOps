package com.fulfillops.common.security;

import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

public record CurrentUser(UUID id, String email, Authentication authentication) {

    public static CurrentUser from(JwtAuthenticationToken token) {
        Jwt jwt = token.getToken();
        return new CurrentUser(UUID.fromString(jwt.getSubject()), jwt.getClaimAsString("email"), token);
    }

    public boolean hasPermission(String permission) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals(permission));
    }
}
