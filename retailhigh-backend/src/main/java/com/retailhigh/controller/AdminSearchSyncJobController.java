package com.retailhigh.controller;

import com.retailhigh.dto.ApiErrorResponse;
import com.retailhigh.dto.PagedResponse;
import com.retailhigh.dto.SearchSyncJobDtos.SearchSyncJobResponse;
import com.retailhigh.repository.jdbc.SearchSyncJobJdbcRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/search-sync-jobs")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin — Search Sync Jobs", description = "ADMIN-only observability over background search-vector reindex jobs")
public class AdminSearchSyncJobController {

    private final SearchSyncJobJdbcRepository jobRepository;

    public AdminSearchSyncJobController(SearchSyncJobJdbcRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    @GetMapping
    @Operation(
            summary = "List search sync jobs with cursor pagination (ADMIN only)",
            description = "Inspects pending, running, completed, or failed search_sync_jobs created by brand/category rename triggers."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Paged search sync jobs"),
            @ApiResponse(responseCode = "400", description = "Invalid filter, sort, dir, limit, or tampered/expired cursor",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer token",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Requires ADMIN role",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public ResponseEntity<PagedResponse<SearchSyncJobResponse>> listSearchSyncJobs(
            @Parameter(description = "Job status filter: pending, running, completed, failed")
            @RequestParam(name = "status", required = false) String status,
            @Parameter(description = "Entity type filter: BRAND, CATEGORY")
            @RequestParam(name = "entity_type", required = false) String entityType,
            @Parameter(description = "Sort field: created_at_desc (default, fixed desc) or created_at_asc (fixed asc)")
            @RequestParam(name = "sort", defaultValue = "created_at_desc") String sort,
            @Parameter(description = "Optional direction override matching the sort's fixed direction")
            @RequestParam(name = "dir", required = false) String dir,
            @Parameter(description = "Page size (1..100, default 20)")
            @RequestParam(name = "limit", defaultValue = "20") int limit,
            @Parameter(description = "Opaque HMAC-signed cursor returned by previous page")
            @RequestParam(name = "cursor", required = false) String cursor
    ) {
        return ResponseEntity.ok(jobRepository.listJobs(status, entityType, sort, dir, limit, cursor));
    }
}
