package com.example.retailx;

import com.example.retailx.data.model.AuthModels.AuthTokenResponse;
import com.example.retailx.data.model.AuthModels.LoginRequest;
import com.example.retailx.data.model.AuthModels.LogoutRequest;
import com.example.retailx.data.network.NetworkClient;
import com.google.gson.Gson;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class AuthModelParsingTest {

    private final Gson gson = NetworkClient.createGson();

    @Test
    public void parsesAuthTokenResponseWithSnakeCaseFields() {
        String json = "{"
                + "\"access_token\":\"jwt-abc\","
                + "\"refresh_token\":\"ref-xyz\","
                + "\"token_type\":\"Bearer\","
                + "\"expires_in_seconds\":900,"
                + "\"user\":{"
                + "  \"id\":\"11111111-1111-1111-1111-111111111111\","
                + "  \"email\":\"manager@retailhigh.test\","
                + "  \"full_name\":\"Store Manager\","
                + "  \"role\":\"STORE_MANAGER\","
                + "  \"store_id\":\"22222222-2222-2222-2222-222222222222\""
                + "}"
                + "}";

        AuthTokenResponse parsed = gson.fromJson(json, AuthTokenResponse.class);
        assertNotNull(parsed);
        assertEquals("jwt-abc", parsed.accessToken);
        assertEquals("ref-xyz", parsed.refreshToken);
        assertEquals("Bearer", parsed.tokenType);
        assertEquals(900L, parsed.expiresInSeconds);
        assertNotNull(parsed.user);
        assertEquals("manager@retailhigh.test", parsed.user.email);
        assertEquals("Store Manager", parsed.user.fullName);
        assertEquals("STORE_MANAGER", parsed.user.role);
        assertEquals("22222222-2222-2222-2222-222222222222", parsed.user.storeId);
    }

    @Test
    public void serializesLoginAndLogoutRequests() {
        String loginJson = gson.toJson(new LoginRequest("staff@retailhigh.test", "StrongPass123!"));
        assertTrue(loginJson.contains("\"email\":\"staff@retailhigh.test\""));
        assertTrue(loginJson.contains("\"password\":\"StrongPass123!\""));

        String logoutJson = gson.toJson(new LogoutRequest("ref-token", false));
        assertTrue(logoutJson.contains("\"refresh_token\":\"ref-token\""));
        assertTrue(logoutJson.contains("\"all_sessions\":false"));
        assertFalse(logoutJson.contains("allSessions"));
    }
}
