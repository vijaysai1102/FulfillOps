package com.fulfillops.identity;

import com.fulfillops.common.error.ApiException;
import com.fulfillops.identity.IdentityDtos.ChangePasswordRequest;
import com.fulfillops.identity.IdentityDtos.LoginRequest;
import com.fulfillops.identity.IdentityDtos.RegisterRequest;
import com.fulfillops.identity.IdentityDtos.TokenResponse;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final UserRepository users;
    private final RoleRepository roles;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final String unknownUserHash;

    public UserService(UserRepository users, RoleRepository roles, RefreshTokenRepository refreshTokens,
                       PasswordEncoder passwordEncoder, TokenService tokenService) {
        this.users = users;
        this.roles = roles;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.unknownUserHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /** Self-registration always yields a customer. Staff roles are granted by an administrator. */
    @Transactional
    public User register(RegisterRequest request) {
        return createUser(request.email(), request.password(), request.fullName(), Set.of(Role.CUSTOMER));
    }

    @Transactional
    public User createUser(String email, String password, String fullName, Set<String> roleNames) {
        String normalizedEmail = email.trim().toLowerCase();
        if (users.findByEmail(normalizedEmail).isPresent()) {
            throw ApiException.conflict("EMAIL_IN_USE", "An account with this email already exists");
        }
        return users.save(new User(normalizedEmail, passwordEncoder.encode(password), fullName.trim(),
                resolveRoles(roleNames)));
    }

    @Transactional
    public TokenResponse login(LoginRequest request) {
        Optional<User> candidate = users.findByEmail(request.email().trim());
        // Hash even for unknown accounts so response time does not reveal which emails exist.
        boolean passwordMatches = passwordEncoder.matches(request.password(),
                candidate.map(User::getPasswordHash).orElse(unknownUserHash));
        User user = candidate.filter(found -> passwordMatches && found.isEnabled())
                .orElseThrow(() -> ApiException.unauthorized("INVALID_CREDENTIALS", "Email or password is incorrect"));
        return tokenService.startSession(user);
    }

    @Transactional(readOnly = true)
    public <T> T readUser(UUID userId, java.util.function.Function<User, T> mapper) {
        return mapper.apply(findUser(userId));
    }

    @Transactional(readOnly = true)
    public <T> Page<T> search(String search, Pageable pageable, java.util.function.Function<User, T> mapper) {
        return users.search(search, pageable).map(mapper);
    }

    @Transactional(readOnly = true)
    public List<Role> listRoles() {
        return roles.findAll();
    }

    @Transactional
    public void rename(UUID userId, String fullName) {
        findUser(userId).rename(fullName.trim());
    }

    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest request) {
        User user = findUser(userId);
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw ApiException.badRequest("WRONG_PASSWORD", "The current password is incorrect");
        }
        user.changePasswordHash(passwordEncoder.encode(request.newPassword()));
        refreshTokens.revokeAllForUser(userId);
    }

    @Transactional
    public void replaceRoles(UUID actorId, UUID userId, Set<String> roleNames) {
        if (actorId.equals(userId) && !roleNames.contains(Role.OPERATIONS_ADMIN)) {
            throw ApiException.conflict("SELF_LOCKOUT", "You cannot remove your own administrator role");
        }
        findUser(userId).replaceRoles(resolveRoles(roleNames));
    }

    @Transactional
    public void changeEnabled(UUID actorId, UUID userId, boolean enabled) {
        if (actorId.equals(userId) && !enabled) {
            throw ApiException.conflict("SELF_LOCKOUT", "You cannot disable your own account");
        }
        findUser(userId).changeEnabled(enabled);
        if (!enabled) {
            refreshTokens.revokeAllForUser(userId);
        }
    }

    private User findUser(UUID userId) {
        return users.findById(userId).orElseThrow(() -> ApiException.notFound("User", userId));
    }

    private List<Role> resolveRoles(Set<String> roleNames) {
        List<Role> resolved = roles.findAllById(roleNames);
        if (resolved.size() != roleNames.size()) {
            throw ApiException.badRequest("UNKNOWN_ROLE", "One or more roles do not exist");
        }
        return resolved;
    }
}
