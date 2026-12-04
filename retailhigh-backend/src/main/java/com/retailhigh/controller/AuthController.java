package com.retailhigh.controller;

import com.retailhigh.dto.ApiErrorResponse;
import com.retailhigh.dto.AuthTokenResponse;
import com.retailhigh.dto.LoginRequest;
import com.retailhigh.dto.LogoutRequest;
import com.retailhigh.dto.RefreshRequest;
import com.retailhigh.exception.BadRequestException;
import com.retailhigh.exception.UnauthorizedException;
import com.retailhigh.security.AuthenticatedUser;
import com.retailhigh.service.auth.AuthService;
import com.retailhigh.service.auth.AuthTokenResult;
import com.retailhigh.service.auth.RefreshResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "JWT login, refresh-token rotation with replay detection, and session logout")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    @SecurityRequirements
    @Operation(
            summary = "Authenticate with email and password",
            description = "Verifies Argon2id password hash and issues an HS256 JWT access token (15-minute TTL) plus an opaque refresh token (7-day TTL)."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Authenticated",
                    content = @Content(schema = @Schema(implementation = AuthTokenResponse.class))),
            @ApiResponse(responseCode = "400", description = "Malformed or invalid request payload",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Invalid credentials or inactive account",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<AuthTokenResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthTokenResult result = authService.login(request.email(), request.password());
        return ResponseEntity.ok(AuthTokenResponse.from(result));
    }

    @PostMapping("/refresh")
    @SecurityRequirements
    @Operation(
            summary = "Rotate refresh token",
            description = "Atomically rotates a valid refresh token using SELECT ... FOR UPDATE. Reuse of an already-rotated token revokes the entire session family and returns 401 TOKEN_REUSE_DETECTED."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Tokens rotated",
                    content = @Content(schema = @Schema(implementation = AuthTokenResponse.class))),
            @ApiResponse(responseCode = "400", description = "Missing or malformed refresh_token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Invalid, expired, revoked, or replayed refresh token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<AuthTokenResponse> refresh(@Valid @RequestBody RefreshRequest request) {
        RefreshResult result = authService.rotateRefreshToken(request.refreshToken());
        return switch (result) {
            case RefreshResult.Rotated rotated -> ResponseEntity.ok(AuthTokenResponse.from(rotated.tokens()));
            case RefreshResult.ReplayDetected ignored ->
                    throw new UnauthorizedException("TOKEN_REUSE_DETECTED", "Refresh token reuse detected; session family revoked");
            case RefreshResult.InvalidToken ignored ->
                    throw new UnauthorizedException("INVALID_REFRESH_TOKEN", "Invalid or expired refresh token");
        };
    }

    @PostMapping("/logout")
    @Operation(
            summary = "Revoke a single refresh session or all user sessions",
            description = "Set all_sessions=false with refresh_token to revoke one session family (no Bearer token required). Set all_sessions=true with a valid Bearer access token to increment token_version and revoke all sessions."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Session(s) revoked"),
            @ApiResponse(responseCode = "400", description = "Missing body or missing refresh_token when all_sessions is false",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Valid Bearer access token required when all_sessions is true",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<Void> logout(
            @RequestBody(required = false) LogoutRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal
    ) {
        if (request == null) {
            throw new BadRequestException("VALIDATION_ERROR", "Request body is required");
        }

        if (request.isAllSessions()) {
            if (principal == null) {
                throw new UnauthorizedException("UNAUTHORIZED", "Valid access token is required for all_sessions logout");
            }
            authService.logoutAllSessions(principal.userId());
            return ResponseEntity.noContent().build();
        }

        if (request.refreshToken() == null || request.refreshToken().isBlank()) {
            throw new BadRequestException("VALIDATION_ERROR", "refresh_token is required when all_sessions is false");
        }
        authService.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }
}
