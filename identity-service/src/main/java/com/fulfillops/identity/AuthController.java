package com.fulfillops.identity;

import com.fulfillops.identity.IdentityDtos.LoginRequest;
import com.fulfillops.identity.IdentityDtos.RefreshRequest;
import com.fulfillops.identity.IdentityDtos.RegisterRequest;
import com.fulfillops.identity.IdentityDtos.TokenResponse;
import com.fulfillops.identity.IdentityDtos.UserResponse;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {

    private final UserService userService;
    private final TokenService tokenService;
    private final RSAKey signingKey;

    public AuthController(UserService userService, TokenService tokenService, RSAKey signingKey) {
        this.userService = userService;
        this.tokenService = tokenService;
        this.signingKey = signingKey;
    }

    @PostMapping("/api/v1/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    UserResponse register(@Valid @RequestBody RegisterRequest request) {
        return UserResponse.from(userService.register(request));
    }

    @PostMapping("/api/v1/auth/login")
    TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return userService.login(request);
    }

    @PostMapping("/api/v1/auth/refresh")
    TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return tokenService.rotate(request.refreshToken());
    }

    @PostMapping("/api/v1/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@Valid @RequestBody RefreshRequest request) {
        tokenService.endSession(request.refreshToken());
    }

    @GetMapping("/.well-known/jwks.json")
    Map<String, Object> publicKeys() {
        return new JWKSet(signingKey.toPublicJWK()).toJSONObject();
    }
}
