package com.example.retailx.data.network;

import com.example.retailx.data.model.ApiErrorResponse;
import com.google.gson.Gson;

import okhttp3.ResponseBody;
import retrofit2.Response;

public final class ApiErrorParser {

    private static final Gson GSON = new Gson();

    private ApiErrorParser() {
    }

    public static final class ParsedError {
        public final int httpStatus;
        public final String errorCode;
        public final String message;
        public final String displayMessage;

        public ParsedError(int httpStatus, String errorCode, String message, String displayMessage) {
            this.httpStatus = httpStatus;
            this.errorCode = errorCode;
            this.message = message;
            this.displayMessage = displayMessage;
        }

        public boolean isVersionConflict() {
            return "VERSION_CONFLICT".equals(errorCode);
        }

        public boolean isInsufficientStock() {
            return "INSUFFICIENT_STOCK".equals(errorCode);
        }

        public boolean isTokenRevokedOrInvalid() {
            return "TOKEN_REUSE_DETECTED".equals(errorCode)
                    || "INVALID_REFRESH_TOKEN".equals(errorCode);
        }
    }

    public static ParsedError parse(Response<?> response) {
        if (response == null) {
            return new ParsedError(0, "NETWORK_ERROR", "No response from server", "No response from server.");
        }
        String raw = null;
        try (ResponseBody errBody = response.errorBody()) {
            if (errBody != null) {
                raw = errBody.string();
            }
        } catch (Exception ignored) {
        }
        return parseRaw(response.code(), raw);
    }

    public static ParsedError parseRaw(int httpStatus, String rawJson) {
        if (rawJson != null && !rawJson.trim().isEmpty()) {
            try {
                ApiErrorResponse dto = GSON.fromJson(rawJson, ApiErrorResponse.class);
                if (dto != null && (dto.errorCode != null || dto.message != null)) {
                    String code = dto.errorCode != null ? dto.errorCode : ("HTTP_" + httpStatus);
                    String msg = dto.message != null ? dto.message : "Request failed";
                    StringBuilder display = new StringBuilder(buildFriendlyMessage(code, msg));
                    if (dto.fieldErrors != null && !dto.fieldErrors.isEmpty()) {
                        for (ApiErrorResponse.FieldErrorItem item : dto.fieldErrors) {
                            if (item != null && item.message != null) {
                                display.append("\n• ");
                                if (item.field != null && !item.field.isEmpty()) {
                                    display.append(item.field).append(": ");
                                }
                                display.append(item.message);
                            }
                        }
                    }
                    return new ParsedError(httpStatus, code, msg, display.toString());
                }
            } catch (Exception ignored) {
            }
        }
        String fallback = "Request failed (HTTP " + httpStatus + ")";
        return new ParsedError(httpStatus, "HTTP_" + httpStatus, fallback, fallback);
    }

    private static String buildFriendlyMessage(String code, String rawMessage) {
        switch (code) {
            case "INVALID_CREDENTIALS":
                return "Invalid email or password.";
            case "VERSION_CONFLICT":
                return "This inventory item was updated by someone else. Reload and try again.";
            case "INSUFFICIENT_STOCK":
                return "Insufficient available stock for this adjustment.";
            case "INVENTORY_ALREADY_EXISTS":
                return "Inventory already exists for this store and product.";
            case "STORE_ACCESS_DENIED":
                return "Access denied for the requested store.";
            case "STORE_NOT_ASSIGNED":
                return "No active store is assigned to your account.";
            case "STORE_INACTIVE":
                return "The assigned or target store is inactive.";
            case "TOKEN_REUSE_DETECTED":
                return "Session security alert: refresh token reuse detected. Please sign in again.";
            case "INVALID_REFRESH_TOKEN":
                return "Your session has expired. Please sign in again.";
            default:
                return rawMessage;
        }
    }
}
