package com.retailhigh.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

public final class SearchSyncJobDtos {

    private SearchSyncJobDtos() {
    }

    public record SearchSyncJobResponse(
            UUID id,
            @JsonProperty("entity_type")
            String entityType,
            @JsonProperty("entity_id")
            UUID entityId,
            String status,
            int attempts,
            @JsonProperty("max_attempts")
            int maxAttempts,
            @JsonProperty("last_processed_product_id")
            UUID lastProcessedProductId,
            @JsonProperty("total_processed")
            int totalProcessed,
            @JsonProperty("lease_owner")
            String leaseOwner,
            @JsonProperty("lease_expires_at")
            String leaseExpiresAt,
            @JsonProperty("next_retry_at")
            String nextRetryAt,
            @JsonProperty("last_error")
            String lastError,
            @JsonProperty("created_at")
            String createdAt,
            @JsonProperty("updated_at")
            String updatedAt,
            @JsonProperty("completed_at")
            String completedAt
    ) {
    }
}
