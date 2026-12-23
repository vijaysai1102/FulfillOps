package com.fulfillops.identity;

import com.fulfillops.common.security.CurrentUser;
import com.fulfillops.common.web.PageRequests;
import com.fulfillops.common.web.PageResponse;
import com.fulfillops.identity.IdentityDtos.ChangePasswordRequest;
import com.fulfillops.identity.IdentityDtos.RoleResponse;
import com.fulfillops.identity.IdentityDtos.UpdateProfileRequest;
import com.fulfillops.identity.IdentityDtos.UpdateRolesRequest;
import com.fulfillops.identity.IdentityDtos.UpdateStatusRequest;
import com.fulfillops.identity.IdentityDtos.UserResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class UserController {

    private static final Set<String> SORTABLE = Set.of("email", "fullName", "createdAt");

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/users/me")
    UserResponse profile(JwtAuthenticationToken token) {
        return userService.readUser(CurrentUser.from(token).id(), UserResponse::from);
    }

    @PutMapping("/users/me")
    UserResponse updateProfile(JwtAuthenticationToken token, @Valid @RequestBody UpdateProfileRequest request) {
        UUID userId = CurrentUser.from(token).id();
        userService.rename(userId, request.fullName());
        return userService.readUser(userId, UserResponse::from);
    }

    @PutMapping("/users/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(JwtAuthenticationToken token, @Valid @RequestBody ChangePasswordRequest request) {
        userService.changePassword(CurrentUser.from(token).id(), request);
    }

    @GetMapping("/users")
    @PreAuthorize("hasAuthority('user:manage')")
    PageResponse<UserResponse> search(@RequestParam(defaultValue = "") String search,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size,
                                      @RequestParam(defaultValue = "createdAt,desc") String sort) {
        return PageResponse.from(userService.search(search, PageRequests.of(page, size, sort, SORTABLE),
                UserResponse::from), Function.identity());
    }

    @PutMapping("/users/{id}/roles")
    @PreAuthorize("hasAuthority('user:manage')")
    UserResponse replaceRoles(JwtAuthenticationToken token, @PathVariable UUID id,
                              @Valid @RequestBody UpdateRolesRequest request) {
        userService.replaceRoles(CurrentUser.from(token).id(), id, request.roles());
        return userService.readUser(id, UserResponse::from);
    }

    @PatchMapping("/users/{id}/status")
    @PreAuthorize("hasAuthority('user:manage')")
    UserResponse changeStatus(JwtAuthenticationToken token, @PathVariable UUID id,
                              @Valid @RequestBody UpdateStatusRequest request) {
        userService.changeEnabled(CurrentUser.from(token).id(), id, request.enabled());
        return userService.readUser(id, UserResponse::from);
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAuthority('user:manage')")
    List<RoleResponse> roles() {
        return userService.listRoles().stream()
                .map(role -> new RoleResponse(role.getName(), role.getDescription(), role.getPermissions())).toList();
    }
}
