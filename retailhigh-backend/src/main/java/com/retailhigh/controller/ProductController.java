package com.retailhigh.controller;

import com.retailhigh.dto.ApiErrorResponse;
import com.retailhigh.dto.PagedResponse;
import com.retailhigh.dto.ProductDtos.CreateProductRequest;
import com.retailhigh.dto.ProductDtos.ProductResponse;
import com.retailhigh.dto.ProductDtos.UpdateProductRequest;
import com.retailhigh.security.AuthenticatedUser;
import com.retailhigh.service.catalogue.ProductService;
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
@RequestMapping("/api/v1/products")
@Tag(name = "Catalogue — Products & Search", description = "Multi-mode product search (exact/FTS/fuzzy), cursor pagination, and ADMIN product management")
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Create product (ADMIN only)",
            description = "Creates an active product (selling_price_paise <= mrp_paise, gst_bps in 0..2800). Synchronous DB trigger populates weighted search_vector."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Product created",
                    content = @Content(schema = @Schema(implementation = ProductResponse.class))),
            @ApiResponse(responseCode = "400", description = "Validation error or price invariant failure",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Requires ADMIN role",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Referenced brand_id or category_id not found",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Duplicate sku or barcode",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<ProductResponse> createProduct(@Valid @RequestBody CreateProductRequest request) {
        ProductResponse created = productService.createProduct(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PatchMapping("/{productId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Partially update product (ADMIN only)", description = "Updates supplied product fields and triggers synchronous search_vector recomputation.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Product updated",
                    content = @Content(schema = @Schema(implementation = ProductResponse.class))),
            @ApiResponse(responseCode = "400", description = "Empty patch or invalid price/field constraint",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Requires ADMIN role",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Product, brand, or category not found",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Duplicate sku or barcode",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<ProductResponse> updateProduct(
            @Parameter(description = "Product UUID") @PathVariable UUID productId,
            @RequestBody UpdateProductRequest request
    ) {
        return ResponseEntity.ok(productService.updateProduct(productId, request));
    }

    @GetMapping("/{productId}")
    @Operation(
            summary = "Get product by ID",
            description = "Returns active product details (ADMIN may view inactive products). Optional store_id attaches store_availability; expiry_date is redacted for CUSTOMER."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Product found",
                    content = @Content(schema = @Schema(implementation = ProductResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Staff/manager scoped to a different store",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Product or store not found",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<ProductResponse> getProduct(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Parameter(description = "Product UUID") @PathVariable UUID productId,
            @Parameter(description = "Optional store UUID for availability overlay")
            @RequestParam(name = "store_id", required = false) UUID storeId
    ) {
        return ResponseEntity.ok(productService.getProduct(user, productId, storeId));
    }

    @GetMapping
    @Operation(
            summary = "Search and filter products with HMAC-signed cursor pagination",
            description = """
                    Supports exact SKU/barcode lookup, PostgreSQL full-text search (simple tsvector + prefix boost), and pg_trgm fuzzy matching.
                    In mode=auto (default): checks exact SKU/barcode -> FTS -> fuzzy fallback.
                    STAFF/STORE_MANAGER are scoped to their assigned store; CUSTOMER sees expiry_date redacted (null).
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Paged search results"),
            @ApiResponse(responseCode = "400", description = "Invalid query mode, sort/dir mismatch, missing store_id for stock/expiry filter, or invalid/expired cursor",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Staff/manager requested foreign store_id",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Requested store_id not found",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<PagedResponse<ProductResponse>> searchProducts(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Parameter(description = "Search text, SKU, or barcode", example = "chakki atta")
            @RequestParam(name = "q", required = false) String q,
            @Parameter(description = "Search mode: auto, exact, fts, fuzzy")
            @RequestParam(name = "mode", defaultValue = "auto") String mode,
            @Parameter(description = "Force fuzzy trigram search when mode=auto")
            @RequestParam(name = "fuzzy", defaultValue = "false") boolean fuzzy,
            @Parameter(description = "Filter by category UUID")
            @RequestParam(name = "category_id", required = false) UUID categoryId,
            @Parameter(description = "Filter by brand UUID")
            @RequestParam(name = "brand_id", required = false) UUID brandId,
            @Parameter(description = "Store UUID for availability overlay (required for STAFF/STORE_MANAGER if omitted, auto-resolved from token)")
            @RequestParam(name = "store_id", required = false) UUID storeId,
            @Parameter(description = "Require available_quantity > 0 in effective store")
            @RequestParam(name = "in_stock_only", defaultValue = "false") boolean inStockOnly,
            @Parameter(description = "Minimum selling_price_paise (inclusive, >= 0)")
            @RequestParam(name = "min_price_paise", required = false) Integer minPricePaise,
            @Parameter(description = "Maximum selling_price_paise (inclusive, >= min_price_paise)")
            @RequestParam(name = "max_price_paise", required = false) Integer maxPricePaise,
            @Parameter(description = "Sort: relevance, price_asc, price_desc, newest, name_asc, expiry_asc (requires effective store)")
            @RequestParam(name = "sort", defaultValue = "relevance") String sort,
            @Parameter(description = "Sort direction: asc or desc (must match fixed direction on *_asc/*_desc sorts)")
            @RequestParam(name = "dir", required = false) String dir,
            @Parameter(description = "Page size (1..100, default 20)")
            @RequestParam(name = "limit", defaultValue = "20") int limit,
            @Parameter(description = "Opaque HMAC-signed keyset pagination cursor")
            @RequestParam(name = "cursor", required = false) String cursor
    ) {
        return ResponseEntity.ok(productService.searchProducts(
                user,
                q,
                mode,
                fuzzy,
                categoryId,
                brandId,
                storeId,
                inStockOnly,
                minPricePaise,
                maxPricePaise,
                sort,
                dir,
                limit,
                cursor
        ));
    }
}
