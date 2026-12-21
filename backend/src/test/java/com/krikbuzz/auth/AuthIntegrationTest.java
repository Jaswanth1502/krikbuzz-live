package com.krikbuzz.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.user.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AuthService authService;
    @Autowired RefreshTokenRepository refreshTokens;

    @Test
    void registerReturnsTokensAndUserRole() throws Exception {
        String name = unique();
        register(name).andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.user.username").value(name))
                .andExpect(jsonPath("$.user.role").value("USER"))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist());
    }

    @Test
    void duplicateEmailIsConflictCaseInsensitive() throws Exception {
        String name = unique();
        register(name).andExpect(status().isCreated());
        post("/api/v1/auth/register", Map.of("email", name.toUpperCase() + "@EXAMPLE.com",
                "username", unique(), "password", "password123"))
                .andExpect(status().isConflict());
    }

    @Test
    void invalidRegistrationListsFieldErrors() throws Exception {
        post("/api/v1/auth/register", Map.of("email", "not-an-email", "username", "a b", "password", "short"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.username").exists())
                .andExpect(jsonPath("$.errors.password").exists());
    }

    @Test
    void loginWithUsernameOrEmail() throws Exception {
        String name = unique();
        register(name);
        post("/api/v1/auth/login", Map.of("login", name, "password", "password123")).andExpect(status().isOk());
        post("/api/v1/auth/login", Map.of("login", name + "@example.com", "password", "password123"))
                .andExpect(status().isOk());
    }

    @Test
    void wrongPasswordIs401WithGenericMessage() throws Exception {
        String name = unique();
        register(name);
        post("/api/v1/auth/login", Map.of("login", name, "password", "wrong-password"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid username/email or password"));
        post("/api/v1/auth/login", Map.of("login", "nobody_" + name, "password", "wrong-password"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid username/email or password"));
    }

    @Test
    void meRequiresTokenAndReturnsProfile() throws Exception {
        mvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized());
        String name = unique();
        String access = body(register(name)).get("accessToken").asText();
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(name));
        mvc.perform(patch("/api/v1/users/me").header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"Cover Drive\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Cover Drive"));
    }

    @Test
    void tamperedTokenIsRejected() throws Exception {
        String access = body(register(unique())).get("accessToken").asText();
        String tampered = access.substring(0, access.length() - 3) + (access.endsWith("AAA") ? "BBB" : "AAA");
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshRotatesAndReuseRevokesEverything() throws Exception {
        JsonNode first = body(register(unique()));
        String oldRefresh = first.get("refreshToken").asText();

        JsonNode second = body(post("/api/v1/auth/refresh", Map.of("refreshToken", oldRefresh)).andExpect(status().isOk()));
        String newRefresh = second.get("refreshToken").asText();
        assertThat(newRefresh).isNotEqualTo(oldRefresh);

        // Replaying the rotated token is treated as theft: it fails and the new token dies too.
        post("/api/v1/auth/refresh", Map.of("refreshToken", oldRefresh)).andExpect(status().isUnauthorized());
        post("/api/v1/auth/refresh", Map.of("refreshToken", newRefresh)).andExpect(status().isUnauthorized());
        long userId = first.get("user").get("id").asLong();
        assertThat(refreshTokens.countByUserIdAndRevokedAtIsNull(userId)).isZero();
    }

    @Test
    void logoutRevokesRefreshToken() throws Exception {
        String refresh = body(register(unique())).get("refreshToken").asText();
        post("/api/v1/auth/logout", Map.of("refreshToken", refresh)).andExpect(status().isNoContent());
        post("/api/v1/auth/refresh", Map.of("refreshToken", refresh)).andExpect(status().isUnauthorized());
    }

    @Test
    void adminEndpointsRequireAdminRole() throws Exception {
        String userToken = body(register(unique())).get("accessToken").asText();
        mvc.perform(get("/api/v1/admin/users").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());

        String adminName = unique();
        authService.createUser(adminName + "@example.com", adminName, "password123", null, Role.ADMIN);
        String adminToken = body(post("/api/v1/auth/login", Map.of("login", adminName, "password", "password123")))
                .get("accessToken").asText();
        mvc.perform(get("/api/v1/admin/users").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.page.totalElements").isNumber());
    }

    // ---------------------------------------------------------------- helpers

    private static String unique() {
        return "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private ResultActions register(String username) throws Exception {
        return post("/api/v1/auth/register",
                Map.of("email", username + "@example.com", "username", username, "password", "password123"));
    }

    private ResultActions post(String url, Map<String, String> payload) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
