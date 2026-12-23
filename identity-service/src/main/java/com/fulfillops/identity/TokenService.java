package com.fulfillops.identity;

import com.fulfillops.common.error.ApiException;
import com.fulfillops.identity.IdentityDtos.TokenResponse;
import com.fulfillops.identity.IdentityDtos.UserResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TokenService {

    private static final Logger log = LoggerFactory.getLogger(TokenService.class);
    private static final int REFRESH_TOKEN_BYTES = 32;

    private final JwtEncoder jwtEncoder;
    private final JwtProperties properties;
    private final RefreshTokenRepository refreshTokens;
    private final UserRepository users;
    private final SecureRandom secureRandom = new SecureRandom();

    public TokenService(JwtEncoder jwtEncoder, JwtProperties properties, RefreshTokenRepository refreshTokens,
                        UserRepository users) {
        this.jwtEncoder = jwtEncoder;
        this.properties = properties;
        this.refreshTokens = refreshTokens;
        this.users = users;
    }

    @Transactional
    public TokenResponse startSession(User user) {
        return issueTokens(user, UUID.randomUUID());
    }

    /**
     * Exchanges a refresh token for a new pair. Presenting an already used token means it was copied, so the whole
     * session family is revoked. That revocation must survive the exception, hence {@code noRollbackFor}.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public TokenResponse rotate(String presentedToken) {
        RefreshToken current = refreshTokens.findByTokenHash(hash(presentedToken)).orElseThrow(this::invalidToken);
        if (current.isRevoked()) {
            log.warn("Refresh token reuse detected for user {}", current.getUserId());
            refreshTokens.revokeFamily(current.getFamilyId());
            throw invalidToken();
        }
        User user = users.findById(current.getUserId()).filter(User::isEnabled).orElseThrow(this::invalidToken);
        if (current.isExpired()) {
            throw invalidToken();
        }
        current.revoke();
        return issueTokens(user, current.getFamilyId());
    }

    @Transactional
    public void endSession(String presentedToken) {
        refreshTokens.findByTokenHash(hash(presentedToken))
                .ifPresent(token -> refreshTokens.revokeFamily(token.getFamilyId()));
    }

    @Transactional
    @Scheduled(cron = "0 15 3 * * *")
    public void deleteExpiredTokens() {
        refreshTokens.deleteExpired();
    }

    private TokenResponse issueTokens(User user, UUID familyId) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.issuer())
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plus(properties.accessTokenTtl()))
                .id(UUID.randomUUID().toString())
                .claim("email", user.getEmail())
                .claim("roles", user.roleNames())
                .claim("permissions", user.permissions())
                .build();
        String accessToken = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(), claims)).getTokenValue();
        String refreshToken = randomToken();
        refreshTokens.save(new RefreshToken(user.getId(), familyId, hash(refreshToken),
                now.plus(properties.refreshTokenTtl())));
        return new TokenResponse(accessToken, refreshToken, "Bearer", properties.accessTokenTtl().toSeconds(),
                UserResponse.from(user));
    }

    private String randomToken() {
        byte[] bytes = new byte[REFRESH_TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private ApiException invalidToken() {
        return ApiException.unauthorized("INVALID_REFRESH_TOKEN", "The session has ended. Sign in again");
    }
}
