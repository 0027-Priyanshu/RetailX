package com.example.retailx;

import com.example.retailx.data.network.ApiErrorParser;
import com.example.retailx.data.network.ApiErrorParser.ParsedError;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ApiErrorParserTest {

    @Test
    public void parsesVersionConflictAndInsufficientStock() {
        String conflictJson = "{"
                + "\"error_code\":\"VERSION_CONFLICT\","
                + "\"message\":\"expected_version 1 does not match current version 2\","
                + "\"timestamp\":\"2026-12-02T15:30:00+05:30\","
                + "\"path\":\"/api/v1/inventory/123\""
                + "}";
        ParsedError conflict = ApiErrorParser.parseRaw(409, conflictJson);
        assertEquals(409, conflict.httpStatus);
        assertTrue(conflict.isVersionConflict());
        assertTrue(conflict.displayMessage.contains("updated by someone else"));

        String stockJson = "{"
                + "\"error_code\":\"INSUFFICIENT_STOCK\","
                + "\"message\":\"Available quantity cannot become negative\""
                + "}";
        ParsedError stockErr = ApiErrorParser.parseRaw(409, stockJson);
        assertTrue(stockErr.isInsufficientStock());
        assertTrue(stockErr.displayMessage.contains("Insufficient available stock"));
    }

    @Test
    public void parsesValidationErrorsWithFieldErrors() {
        String json = "{"
                + "\"error_code\":\"VALIDATION_ERROR\","
                + "\"message\":\"Validation failed\","
                + "\"field_errors\":["
                + "  {\"field\":\"pincode\",\"message\":\"pincode must be a valid 6-digit Indian pincode\"}"
                + "]"
                + "}";
        ParsedError err = ApiErrorParser.parseRaw(400, json);
        assertEquals("VALIDATION_ERROR", err.errorCode);
        assertTrue(err.displayMessage.contains("pincode"));
        assertTrue(err.displayMessage.contains("6-digit Indian pincode"));
    }

    @Test
    public void parsesTokenReuseDetected() {
        String json = "{\"error_code\":\"TOKEN_REUSE_DETECTED\",\"message\":\"Token reuse detected\"}";
        ParsedError err = ApiErrorParser.parseRaw(401, json);
        assertTrue(err.isTokenRevokedOrInvalid());
        assertTrue(err.displayMessage.contains("reuse detected"));
    }
}
