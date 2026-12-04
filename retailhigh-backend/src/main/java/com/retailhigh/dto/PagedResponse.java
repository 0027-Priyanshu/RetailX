package com.retailhigh.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record PagedResponse<T>(
        List<T> items,
        @JsonProperty("next_cursor")
        String nextCursor,
        @JsonProperty("has_next")
        boolean hasNext
) {
}
