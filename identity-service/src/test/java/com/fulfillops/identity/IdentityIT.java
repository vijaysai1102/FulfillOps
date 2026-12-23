package com.fulfillops.identity;

import static com.fulfillops.common.test.TestUsers.user;
import static com.fulfillops.common.test.TestUsers.userWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fulfillops.common.test.PostgresIntegrationTest;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = {"fulfillops.demo-data.enabled=true", "fulfillops.demo-data.password=integration-pass"})
@AutoConfigureMockMvc
class IdentityIT extends PostgresIntegrationTest {

    private static final String PASSWORD = "correct-horse-battery";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void registersCustomerWithHashedPassword() throws Exception {
        String email = uniqueEmail();
        register(email).andExpect(status().isCreated())
                .andExpect(jsonPath("$.roles", contains("CUSTOMER")))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        assertThat(jdbcTemplate.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email))
                .startsWith("$2").doesNotContain(PASSWORD);
    }

    @Test
    void rejectsDuplicateEmailIgnoringCase() throws Exception {
        String email = uniqueEmail();
        register(email);
        register(email.toUpperCase()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_IN_USE"));
    }

    @Test
    void reportsInvalidRegistrationFields() throws Exception {
        send(post("/api/v1/auth/register"), Map.of("email", "nope", "password", "short", "fullName", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.email").exists())
                .andExpect(jsonPath("$.fieldErrors.password").exists())
                .andExpect(jsonPath("$.correlationId").exists());
    }

    @Test
    void issuedTokenAuthenticatesRequests() throws Exception {
        JsonNode session = loginNewCustomer();

        mockMvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + session.get("accessToken").asText())
                        .header("X-Correlation-Id", "identity-trace-1"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-Id", "identity-trace-1"))
                .andExpect(jsonPath("$.permissions", contains("order:create")));
    }

    @Test
    void rejectsWrongPasswordAndUnknownUserIdentically() throws Exception {
        String email = uniqueEmail();
        register(email);
        for (String candidate : new String[] {email, uniqueEmail()}) {
            send(post("/api/v1/auth/login"), Map.of("email", candidate, "password", "wrong-password"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
    }

    @Test
    void rotatesRefreshTokenAndRevokesFamilyOnReuse() throws Exception {
        String original = loginNewCustomer().get("refreshToken").asText();
        String rotated = read(refresh(original).andExpect(status().isOk())).get("refreshToken").asText();

        refresh(original).andExpect(status().isUnauthorized());
        refresh(rotated).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutEndsSession() throws Exception {
        String refreshToken = loginNewCustomer().get("refreshToken").asText();
        send(post("/api/v1/auth/logout"), Map.of("refreshToken", refreshToken)).andExpect(status().isNoContent());
        refresh(refreshToken).andExpect(status().isUnauthorized());
    }

    @Test
    void updatesProfileAndPassword() throws Exception {
        JsonNode session = loginNewCustomer();
        UUID userId = UUID.fromString(session.at("/user/id").asText());

        send(put("/api/v1/users/me").with(user(userId)), Map.of("fullName", "Renamed User"))
                .andExpect(jsonPath("$.fullName").value("Renamed User"));
        send(put("/api/v1/users/me/password").with(user(userId)),
                Map.of("currentPassword", "not-the-password", "newPassword", "another-password"))
                .andExpect(status().isBadRequest());
        send(put("/api/v1/users/me/password").with(user(userId)),
                Map.of("currentPassword", PASSWORD, "newPassword", "another-password"))
                .andExpect(status().isNoContent());
        refresh(session.get("refreshToken").asText()).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyAdministratorsManageUsers() throws Exception {
        mockMvc.perform(get("/api/v1/users")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/users").with(userWith("order:create"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/users").param("search", "avery").with(userWith("user:manage")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].roles", contains("OPERATIONS_ADMIN")));
        mockMvc.perform(get("/api/v1/roles").with(userWith("user:manage")))
                .andExpect(jsonPath("$.length()").value(4));
    }

    @Test
    void administratorChangesRolesAndDisablesAccount() throws Exception {
        JsonNode session = loginNewCustomer();
        String userId = session.at("/user/id").asText();

        send(put("/api/v1/users/{id}/roles", userId).with(userWith("user:manage")),
                Map.of("roles", new String[] {"INVENTORY_MANAGER"}))
                .andExpect(jsonPath("$.permissions", hasItem("inventory:write")))
                .andExpect(jsonPath("$.permissions", not(hasItem("order:create"))));
        send(put("/api/v1/users/{id}/roles", userId).with(userWith("user:manage")),
                Map.of("roles", new String[] {"SUPERUSER"})).andExpect(status().isBadRequest());
        send(patch("/api/v1/users/{id}/status", userId).with(userWith("user:manage")), Map.of("enabled", false))
                .andExpect(jsonPath("$.enabled").value(false));
        refresh(session.get("refreshToken").asText()).andExpect(status().isUnauthorized());
    }

    @Test
    void administratorCannotLockThemselvesOut() throws Exception {
        UUID administratorId = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE email = 'admin@fulfillops.example'", UUID.class);
        send(put("/api/v1/users/{id}/roles", administratorId).with(user(administratorId, "user:manage")),
                Map.of("roles", new String[] {"CUSTOMER"})).andExpect(status().isConflict());
        send(patch("/api/v1/users/{id}/status", administratorId).with(user(administratorId, "user:manage")),
                Map.of("enabled", false)).andExpect(status().isConflict());
    }

    @Test
    void publishesOnlyThePublicKey() throws Exception {
        mockMvc.perform(get("/.well-known/jwks.json")).andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].n").exists())
                .andExpect(jsonPath("$.keys[0].d").doesNotExist());
    }

    private JsonNode loginNewCustomer() throws Exception {
        String email = uniqueEmail();
        register(email);
        return read(send(post("/api/v1/auth/login"), Map.of("email", email, "password", PASSWORD))
                .andExpect(status().isOk()));
    }

    private ResultActions register(String email) throws Exception {
        return send(post("/api/v1/auth/register"), Map.of("email", email, "password", PASSWORD, "fullName", "Test User"));
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return send(post("/api/v1/auth/refresh"), Map.of("refreshToken", refreshToken));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private JsonNode read(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static String uniqueEmail() {
        return UUID.randomUUID() + "@test.example";
    }
}
