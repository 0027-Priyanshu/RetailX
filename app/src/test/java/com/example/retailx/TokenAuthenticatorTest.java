package com.example.retailx;

import com.example.retailx.data.auth.InMemoryTokenStorage;
import com.example.retailx.data.auth.SessionManager;
import com.example.retailx.data.model.AuthModels.AuthTokenResponse;
import com.example.retailx.data.model.AuthModels.UserSummary;
import com.example.retailx.data.model.InventoryModels.CreateInventoryRequest;
import com.example.retailx.data.model.InventoryModels.InventoryResponse;
import com.example.retailx.data.model.ProductModels.BrandListResponse;
import com.example.retailx.data.network.NetworkClient;
import com.example.retailx.data.network.RetailhighApi;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import retrofit2.Response;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class TokenAuthenticatorTest {

    private MockWebServer server;
    private InMemoryTokenStorage storage;
    private AtomicReference<String> expiredCode;
    private RetailhighApi api;

    @Before
    public void setUp() throws IOException {
        server = new MockWebServer();
        server.start();

        storage = new InMemoryTokenStorage();
        AuthTokenResponse initial = new AuthTokenResponse();
        initial.accessToken = "expired-access";
        initial.refreshToken = "valid-refresh-1";
        initial.user = new UserSummary();
        initial.user.email = "staff@retailhigh.test";
        initial.user.role = "STAFF";
        storage.saveSession(initial);

        expiredCode = new AtomicReference<>();
        SessionManager sessionManager = new SessionManager() {
            @Override
            public void notifySessionExpired(String errorCode, String message) {
                expiredCode.set(errorCode);
            }
        };

        api = NetworkClient.buildApi(
                server.url("/").toString(),
                storage,
                sessionManager,
                NetworkClient.createGson()
        );
    }

    @After
    public void tearDown() throws IOException {
        server.shutdown();
    }

    @Test
    public void refreshesAndRetriesIdempotentGetOn401() throws Exception {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if ("/api/v1/auth/refresh".equals(request.getPath())) {
                    return new MockResponse()
                            .setResponseCode(200)
                            .setBody("{\"access_token\":\"fresh-access\",\"refresh_token\":\"valid-refresh-2\",\"token_type\":\"Bearer\",\"expires_in_seconds\":900}");
                }
                if ("/api/v1/brands?active_only=true".equals(request.getPath())) {
                    String auth = request.getHeader("Authorization");
                    if ("Bearer fresh-access".equals(auth)) {
                        return new MockResponse().setResponseCode(200).setBody("{\"items\":[]}");
                    }
                    return new MockResponse().setResponseCode(401).setBody("{\"error_code\":\"UNAUTHORIZED\",\"message\":\"Expired\"}");
                }
                return new MockResponse().setResponseCode(404);
            }
        });

        Response<BrandListResponse> resp = api.listBrands(true, null).execute();
        assertTrue(resp.isSuccessful());
        assertEquals("fresh-access", storage.getAccessToken());
        assertEquals("valid-refresh-2", storage.getRefreshToken());
        assertEquals(3, server.getRequestCount());
    }

    @Test
    public void refreshesSessionWithoutReplayingNonIdempotentPost() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(401).setBody("{\"error_code\":\"UNAUTHORIZED\",\"message\":\"Expired\"}"));
        server.enqueue(new MockResponse().setResponseCode(200).setBody(
                "{\"access_token\":\"fresh-access\",\"refresh_token\":\"valid-refresh-2\",\"token_type\":\"Bearer\",\"expires_in_seconds\":900}"
        ));

        CreateInventoryRequest req = new CreateInventoryRequest();
        req.productId = "11111111-1111-1111-1111-111111111111";
        req.quantityOnHand = 10;

        Response<InventoryResponse> resp = api.createInventory(req).execute();
        assertEquals(401, resp.code());
        assertEquals("fresh-access", storage.getAccessToken());
        assertEquals(2, server.getRequestCount());
    }

    @Test
    public void clearsSessionAndSignalsExpirationOnTokenReuseDetected() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(401).setBody("{\"error_code\":\"UNAUTHORIZED\",\"message\":\"Expired\"}"));
        server.enqueue(new MockResponse().setResponseCode(401).setBody("{\"error_code\":\"TOKEN_REUSE_DETECTED\",\"message\":\"Reuse detected\"}"));

        Response<BrandListResponse> resp = api.listBrands(true, null).execute();
        assertEquals(401, resp.code());
        assertFalse(storage.isLoggedIn());
        assertNotNull(expiredCode.get());
        assertEquals("TOKEN_REUSE_DETECTED", expiredCode.get());
    }
}
