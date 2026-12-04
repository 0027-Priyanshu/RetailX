package com.retailhigh.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record ApiErrorResponse(
        String timestamp,
        int status,
        @JsonProperty("error_code") String errorCode,
        String message,
        String path,
        @JsonProperty("trace_id") String traceId,
        @JsonProperty("field_errors") List<FieldErrorItem> fieldErrors
) {
    public record FieldErrorItem(
            String field,
            String message
    ) {
    }
}
