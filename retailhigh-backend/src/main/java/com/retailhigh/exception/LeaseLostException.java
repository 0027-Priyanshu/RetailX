package com.retailhigh.exception;

import java.util.UUID;

public class LeaseLostException extends RuntimeException {

    private final UUID jobId;
    private final String workerInstanceId;

    public LeaseLostException(UUID jobId, String workerInstanceId, String message) {
        super(message);
        this.jobId = jobId;
        this.workerInstanceId = workerInstanceId;
    }

    public UUID getJobId() {
        return jobId;
    }

    public String getWorkerInstanceId() {
        return workerInstanceId;
    }
}
