package com.retailhigh.controller;

import com.retailhigh.dto.ApiErrorResponse;
import com.retailhigh.dto.BrandDtos.BrandListResponse;
import com.retailhigh.dto.BrandDtos.BrandResponse;
import com.retailhigh.dto.BrandDtos.CreateBrandRequest;
import com.retailhigh.dto.BrandDtos.UpdateBrandRequest;
import com.retailhigh.service.catalogue.BrandService;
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
@RequestMapping("/api/v1/brands")
@Tag(name = "Catalogue — Brands", description = "Brand listing (all authenticated roles) and brand management (ADMIN)")
public class BrandController {

    private final BrandService brandService;

    public BrandController(BrandService brandService) {
        this.brandService = brandService;
    }

    @GetMapping
    @Operation(summary = "List brands", description = "Lists brands ordered by name. Accessible to all authenticated users.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Brands returned",
                    content = @Content(schema = @Schema(implementation = BrandListResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<BrandListResponse> listBrands(
            @Parameter(description = "Filter only active brands (default true)")
            @RequestParam(name = "active_only", defaultValue = "true") boolean activeOnly,
            @Parameter(description = "Optional case-insensitive substring filter on brand name")
            @RequestParam(name = "q", required = false) String q
    ) {
        return ResponseEntity.ok(brandService.listBrands(activeOnly, q));
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create brand (ADMIN only)", description = "Creates a new brand with unique name and slug.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Brand created",
                    content = @Content(schema = @Schema(implementation = BrandResponse.class))),
            @ApiResponse(responseCode = "400", description = "Validation error",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Requires ADMIN role",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Brand name or slug already exists",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<BrandResponse> createBrand(@Valid @RequestBody CreateBrandRequest request) {
        BrandResponse created = brandService.createBrand(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PatchMapping("/{brandId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Update brand (ADMIN only)",
            description = "Updates brand fields. Changing the brand name triggers an asynchronous search_sync_jobs reindex across dependent products."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Brand updated",
                    content = @Content(schema = @Schema(implementation = BrandResponse.class))),
            @ApiResponse(responseCode = "400", description = "Empty patch or validation error",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Requires ADMIN role",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Brand not found",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Brand name or slug conflict",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<BrandResponse> updateBrand(
            @Parameter(description = "Brand UUID") @PathVariable UUID brandId,
            @RequestBody UpdateBrandRequest request
    ) {
        return ResponseEntity.ok(brandService.updateBrand(brandId, request));
    }
}
