package com.retailhigh.controller;

import com.retailhigh.dto.ApiErrorResponse;
import com.retailhigh.dto.InventoryDtos.CreateInventoryRequest;
import com.retailhigh.dto.InventoryDtos.InventoryResponse;
import com.retailhigh.dto.InventoryDtos.PatchInventoryRequest;
import com.retailhigh.dto.PagedResponse;
import com.retailhigh.security.AuthenticatedUser;
import com.retailhigh.service.inventory.InventoryService;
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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
@RequestMapping("/api/v1/inventory")
@PreAuthorize("hasAnyRole('ADMIN', 'STORE_MANAGER', 'STAFF')")
@Tag(name = "Inventory", description = "Store-scoped inventory creation, listing, lookup, and atomic delta updates (ADMIN, STORE_MANAGER, STAFF)")
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @PostMapping
    @Operation(
            summary = "Create store inventory record (ADMIN, STORE_MANAGER, STAFF)",
            description = """
                    Creates an initial inventory row for (store_id, product_id).
                    STAFF and STORE_MANAGER are restricted to their assigned active store; ADMIN must specify an active store_id.
                    Duplicate (store_id, product_id) returns 409 INVENTORY_ALREADY_EXISTS without overwriting existing stock.
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Inventory record created",
                    content = @Content(schema = @Schema(implementation = InventoryResponse.class))),
            @ApiResponse(responseCode = "400", description = "Validation error (missing store_id for ADMIN, negative quantities, reserved > on_hand)",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "CUSTOMER forbidden, unassigned/inactive store staff, or foreign store_id",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Store or product not found",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "INVENTORY_ALREADY_EXISTS for (store_id, product_id)",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "422", description = "Target store is inactive (ADMIN)",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<InventoryResponse> createInventory(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody CreateInventoryRequest request
    ) {
        InventoryResponse created = inventoryService.createInventory(user, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    @Operation(
            summary = "List inventory items with keyset cursor pagination",
            description = "CUSTOMER is denied (403). STAFF and STORE_MANAGER are restricted to their assigned store; ADMIN may query across all stores or filter by store_id."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Paged inventory rows"),
            @ApiResponse(responseCode = "400", description = "Invalid sort/dir, limit, or invalid/expired cursor",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "CUSTOMER forbidden or staff requested another store",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Requested store_id not found",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<PagedResponse<InventoryResponse>> listInventory(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Parameter(description = "Optional store UUID filter (ADMIN only for arbitrary stores; must match assigned store for STAFF/STORE_MANAGER)")
            @RequestParam(name = "store_id", required = false) UUID storeId,
            @Parameter(description = "Optional product UUID filter")
            @RequestParam(name = "product_id", required = false) UUID productId,
            @Parameter(description = "Filter rows where available_quantity <= reorder_threshold")
            @RequestParam(name = "low_stock_only", defaultValue = "false") boolean lowStockOnly,
            @Parameter(description = "Sort: id_asc, expiry_asc (NULLS LAST), available_asc")
            @RequestParam(name = "sort", defaultValue = "id_asc") String sort,
            @Parameter(description = "Sort direction (must be asc for *_asc sorts)")
            @RequestParam(name = "dir", required = false) String dir,
            @Parameter(description = "Page size (1..100, default 20)")
            @RequestParam(name = "limit", defaultValue = "20") int limit,
            @Parameter(description = "Opaque HMAC-signed cursor")
            @RequestParam(name = "cursor", required = false) String cursor
    ) {
        return ResponseEntity.ok(inventoryService.listInventory(
                user, storeId, productId, lowStockOnly, sort, dir, limit, cursor
        ));
    }

    @GetMapping("/{inventoryId}")
    @Operation(
            summary = "Get inventory record by ID",
            description = "Returns 404 INVENTORY_NOT_FOUND for nonexistent IDs or inventory belonging to another store (anti-enumeration)."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Inventory item returned",
                    content = @Content(schema = @Schema(implementation = InventoryResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "CUSTOMER or unassigned/inactive store staff",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Inventory item not found in caller scope",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<InventoryResponse> getInventory(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Parameter(description = "Inventory UUID") @PathVariable UUID inventoryId
    ) {
        return ResponseEntity.ok(inventoryService.getInventory(user, inventoryId));
    }

    @PatchMapping("/{inventoryId}")
    @Operation(
            summary = "Atomically adjust stock quantities or metadata",
            description = """
                    Executes a single-statement atomic PostgreSQL UPDATE ... RETURNING with optimistic concurrency (optional expected_version)
                    and non-negative / reserved <= quantity_on_hand invariants.
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Inventory updated atomically",
                    content = @Content(schema = @Schema(implementation = InventoryResponse.class))),
            @ApiResponse(responseCode = "400", description = "Empty patch, invalid null field, or integer overflow delta",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "CUSTOMER or unassigned/inactive store staff",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Inventory item not found in caller scope",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "VERSION_CONFLICT or INSUFFICIENT_STOCK",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<InventoryResponse> patchInventory(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Parameter(description = "Inventory UUID") @PathVariable UUID inventoryId,
            @RequestBody PatchInventoryRequest request
    ) {
        return ResponseEntity.ok(inventoryService.patchInventory(user, inventoryId, request));
    }
}
