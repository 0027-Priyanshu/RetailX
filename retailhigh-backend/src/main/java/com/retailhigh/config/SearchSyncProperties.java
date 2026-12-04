package com.retailhigh.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "retailhigh.search-sync")
public record SearchSyncProperties(
        boolean schedulerEnabled,
        int batchSize,
        int leaseSeconds,
        long pollIntervalMillis,
        long heartbeatIntervalMillis
) {
    public SearchSyncProperties {
        if (batchSize <= 0) {
            batchSize = 1000;
        }
        if (leaseSeconds <= 0) {
            leaseSeconds = 60;
        }
        if (pollIntervalMillis <= 0) {
            pollIntervalMillis = 2000L;
        }
        if (heartbeatIntervalMillis <= 0) {
            heartbeatIntervalMillis = 20000L;
        }
    }
}
