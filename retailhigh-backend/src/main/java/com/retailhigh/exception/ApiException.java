package com.retailhigh.exception;

import org.springframework.http.HttpStatusCode;

public abstract class ApiException extends RuntimeException {

    private final HttpStatusCode status;
    private final String errorCode;

    protected ApiException(HttpStatusCode status, String errorCode, String message) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
    }

    protected ApiException(HttpStatusCode status, String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.errorCode = errorCode;
    }

    public HttpStatusCode getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
