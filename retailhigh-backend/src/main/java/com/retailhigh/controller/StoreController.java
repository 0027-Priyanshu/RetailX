package com.retailhigh.controller;

import com.retailhigh.dto.ApiErrorResponse;
import com.retailhigh.dto.PagedResponse;
import com.retailhigh.dto.StoreDtos.CreateStoreRequest;
import com.retailhigh.dto.StoreDtos.StoreResponse;
import com.retailhigh.dto.StoreDtos.UpdateStoreRequest;
import com.retailhigh.service.store.StoreService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/stores")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Stores", description = "ADMIN-only store lifecycle management (create, list, retrieve, update)")
public class StoreController {

    private final StoreService storeService;

    public StoreController(StoreService storeService) {
        this.storeService = storeService;
    }

    @PostMapping
    @Operation(
            summary = "Create store (ADMIN only)",
            description = "Creates a physical supermarket store with unique store code and Indian address/pincode validation."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Store created",
                    content = @Content(schema = @Schema(implementation = StoreResponse.class))),
            @ApiResponse(responseCode = "400", description = "Validation error (e.g. invalid pincode or timezone)",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Requires ADMIN role",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Store code already exists",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<StoreResponse> createStore(@Valid @RequestBody CreateStoreRequest request) {
        StoreResponse created = storeService.createStore(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    @Operation(
            summary = "List stores with keyset cursor pagination (ADMIN only)",
            description = "Lists stores with optional active_only, city, and substring q filters plus HMAC-signed cursor pagination."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Paged store rows"),
            @ApiResponse(responseCode = "400", description = "Invalid sort/dir, limit, or invalid/expired cursor",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Requires ADMIN role",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<PagedResponse<StoreResponse>> listStores(
            @Parameter(description = "Optional active filter (true=active only, false=inactive only, omit for all)")
            @RequestParam(name = "active_only", required = false) Boolean activeOnly,
            @Parameter(description = "Optional exact case-insensitive city filter")
            @RequestParam(name = "city", required = false) String city,
            @Parameter(description = "Optional case-insensitive substring search across name, code, city, or locality")
            @RequestParam(name = "q", required = false) String q,
            @Parameter(description = "Sort: name_asc (default), created_at_desc, id_asc")
            @RequestParam(name = "sort", defaultValue = "name_asc") String sort,
            @Parameter(description = "Optional direction override matching the sort's fixed direction")
            @RequestParam(name = "dir", required = false) String dir,
            @Parameter(description = "Page size (1..100, default 20)")
            @RequestParam(name = "limit", defaultValue = "20") int limit,
            @Parameter(description = "Opaque HMAC-signed keyset cursor")
            @RequestParam(name = "cursor", required = false) String cursor
    ) {
        return ResponseEntity.ok(storeService.listStores(activeOnly, city, q, sort, dir, limit, cursor));
    }

    @GetMapping("/{storeId}")
    @Operation(summary = "Get store by ID (ADMIN only)", description = "Retrieves a single store by UUID.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Store returned",
                    content = @Content(schema = @Schema(implementation = StoreResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Requires ADMIN role",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Store not found",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<StoreResponse> getStore(@Parameter(description = "Store UUID") @PathVariable UUID storeId) {
        return ResponseEntity.ok(storeService.getStore(storeId));
    }

    @PatchMapping("/{storeId}")
    @Operation(
            summary = "Partially update store (ADMIN only)",
            description = "Updates supplied store fields using PatchField semantics. Setting is_active=false blocks assigned staff/managers from store access."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Store updated",
                    content = @Content(schema = @Schema(implementation = StoreResponse.class))),
            @ApiResponse(responseCode = "400", description = "Empty patch or validation error",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Requires ADMIN role",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Store not found",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Store code already exists",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<StoreResponse> updateStore(
            @Parameter(description = "Store UUID") @PathVariable UUID storeId,
            @RequestBody UpdateStoreRequest request
    ) {
        return ResponseEntity.ok(storeService.updateStore(storeId, request));
    }
}
