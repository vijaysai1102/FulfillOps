package com.fulfillops.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fulfillops.common.error.ApiErrorFactory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
public class ResourceServerConfiguration {

    private static final String[] INFRASTRUCTURE_PATHS = {
        "/actuator/health/**", "/actuator/prometheus", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html"
    };

    private final ObjectMapper objectMapper;

    public ResourceServerConfiguration(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http,
                                    @Value("${fulfillops.security.public-paths:}") List<String> publicPaths)
            throws Exception {
        return http
                // Tokens travel in the Authorization header, never in cookies, so CSRF does not apply.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(INFRASTRUCTURE_PATHS).permitAll()
                        .requestMatchers(publicPaths.toArray(String[]::new)).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(server -> server
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(permissionConverter()))
                        .authenticationEntryPoint((request, response, failure) -> writeError(request, response,
                                HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "A valid access token is required")))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint((request, response, failure) -> writeError(request, response,
                                HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "A valid access token is required"))
                        .accessDeniedHandler((request, response, failure) -> writeError(request, response,
                                HttpStatus.FORBIDDEN, "ACCESS_DENIED", "You do not have permission for this operation")))
                .build();
    }

    public static JwtAuthenticationConverter permissionConverter() {
        JwtGrantedAuthoritiesConverter permissions = new JwtGrantedAuthoritiesConverter();
        permissions.setAuthoritiesClaimName("permissions");
        permissions.setAuthorityPrefix("");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(permissions);
        return converter;
    }

    private void writeError(HttpServletRequest request, HttpServletResponse response, HttpStatus status, String code,
                            String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), ApiErrorFactory.create(status, code, message, request));
    }
}
