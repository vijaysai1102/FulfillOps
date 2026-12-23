package com.fulfillops.common.test;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.UUID;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

public final class TestUsers {

    private TestUsers() {
    }

    public static RequestPostProcessor userWith(String... permissions) {
        return user(UUID.randomUUID(), permissions);
    }

    public static RequestPostProcessor user(UUID id, String... permissions) {
        return jwt().jwt(token -> token.subject(id.toString()).claim("email", "user-" + id + "@test.example"))
                .authorities(AuthorityUtils.createAuthorityList(permissions));
    }
}
