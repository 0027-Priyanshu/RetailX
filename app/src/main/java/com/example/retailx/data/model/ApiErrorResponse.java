package com.example.retailx.data.model;

import com.google.gson.annotations.SerializedName;

import java.util.List;

public class ApiErrorResponse {
    @SerializedName("timestamp")
    public String timestamp;

    @SerializedName("status")
    public int status;

    @SerializedName("error_code")
    public String errorCode;

    @SerializedName("message")
    public String message;

    @SerializedName("path")
    public String path;

    @SerializedName("trace_id")
    public String traceId;

    @SerializedName("field_errors")
    public List<FieldErrorItem> fieldErrors;

    public static class FieldErrorItem {
        @SerializedName("field")
        public String field;

        @SerializedName("message")
        public String message;
    }
}
