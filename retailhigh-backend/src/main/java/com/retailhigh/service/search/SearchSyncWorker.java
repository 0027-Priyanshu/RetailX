package com.retailhigh.service.search;

import com.retailhigh.config.SearchSyncProperties;
import com.retailhigh.exception.LeaseLostException;
import com.retailhigh.repository.jdbc.SearchSyncJobJdbcRepository;
import com.retailhigh.repository.jdbc.SearchSyncJobJdbcRepository.BatchResult;
import com.retailhigh.repository.jdbc.SearchSyncJobJdbcRepository.SearchSyncJobRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class SearchSyncWorker {

    private static final Logger log = LoggerFactory.getLogger(SearchSyncWorker.class);

    private final SearchSyncJobJdbcRepository jobRepository;
    private final SearchSyncProperties properties;
    private final String defaultWorkerInstanceId = "worker-" + UUID.randomUUID();
    private final Map<UUID, ActiveLease> activeLeases = new ConcurrentHashMap<>();

    public SearchSyncWorker(SearchSyncJobJdbcRepository jobRepository, SearchSyncProperties properties) {
        this.jobRepository = jobRepository;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${retailhigh.search-sync.poll-interval-millis:2000}")
    public void scheduledPoll() {
        if (!properties.schedulerEnabled()) {
            return;
        }
        try {
            while (pollAndProcessOnce(defaultWorkerInstanceId)) {
                // Drain immediately until queue has no claimable jobs
            }
        } catch (LeaseLostException ex) {
            log.warn("Scheduled poll aborted active job due to lost lease: {}", ex.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${retailhigh.search-sync.heartbeat-interval-millis:20000}")
    public void scheduledHeartbeat() {
        if (!properties.schedulerEnabled() || activeLeases.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, ActiveLease> entry : activeLeases.entrySet()) {
            UUID jobId = entry.getKey();
            ActiveLease lease = entry.getValue();
            try {
                jobRepository.renewHeartbeat(jobId, lease.workerInstanceId(), properties.leaseSeconds());
            } catch (LeaseLostException ex) {
                log.warn("Heartbeat lost lease for jobId={} owner={}", jobId, lease.workerInstanceId());
                lease.cancelled().set(true);
            } catch (Exception ex) {
                log.warn("Heartbeat renewal failed for jobId={}: {}", jobId, ex.getMessage());
            }
        }
    }

    public boolean pollAndProcessOnce() {
        return pollAndProcessOnce(defaultWorkerInstanceId);
    }

    public boolean pollAndProcessOnce(String workerInstanceId) {
        jobRepository.sweepExpiredPoisonJobs();
        Optional<SearchSyncJobRow> claimed = jobRepository.claimNextJob(workerInstanceId, properties.leaseSeconds());
        if (claimed.isEmpty()) {
            return false;
        }
        processClaimedJob(claimed.get(), workerInstanceId, properties.batchSize());
        return true;
    }

    public void processClaimedJob(SearchSyncJobRow initialJob, String workerInstanceId, int batchSize) {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        ActiveLease lease = new ActiveLease(workerInstanceId, cancelled);
        activeLeases.put(initialJob.id(), lease);

        SearchSyncJobRow current = initialJob;
        try {
            while (!cancelled.get()) {
                BatchResult result = jobRepository.processBatchAndFence(
                        current,
                        workerInstanceId,
                        batchSize,
                        properties.leaseSeconds()
                );
                if (result.completed()) {
                    return;
                }
                current = current.withCursor(result.lastProcessedProductId());
            }
            throw new LeaseLostException(initialJob.id(), workerInstanceId, "Heartbeat cancelled job " + initialJob.id());
        } catch (LeaseLostException ex) {
            log.warn("Stopping stale search sync execution for jobId={} owner={}: {}",
                    initialJob.id(), workerInstanceId, ex.getMessage());
            throw ex;
        } catch (Exception ex) {
            log.error("Search sync jobId={} failed on attempt {}/{}: {}",
                    initialJob.id(), current.attempts(), current.maxAttempts(), ex.getMessage(), ex);
            jobRepository.releaseAfterFailure(
                    current.id(),
                    current.entityType(),
                    current.entityId(),
                    workerInstanceId,
                    current.attempts(),
                    current.maxAttempts(),
                    ex.getMessage()
            );
        } finally {
            activeLeases.remove(initialJob.id(), lease);
        }
    }

    private record ActiveLease(String workerInstanceId, AtomicBoolean cancelled) {
    }
}
