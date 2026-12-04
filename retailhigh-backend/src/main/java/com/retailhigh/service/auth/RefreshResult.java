package com.retailhigh.service.auth;

import java.util.UUID;

public sealed interface RefreshResult
        permits RefreshResult.Rotated, RefreshResult.InvalidToken, RefreshResult.ReplayDetected {

    record Rotated(AuthTokenResult tokens) implements RefreshResult {
    }

    record InvalidToken() implements RefreshResult {
    }

    record ReplayDetected(UUID familyId, UUID userId) implements RefreshResult {
    }
}
