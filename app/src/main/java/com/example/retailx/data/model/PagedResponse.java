package com.example.retailx.data.model;

import com.google.gson.annotations.SerializedName;

import java.util.Collections;
import java.util.List;

public class PagedResponse<T> {
    @SerializedName("items")
    public List<T> items;

    @SerializedName("next_cursor")
    public String nextCursor;

    @SerializedName("has_next")
    public boolean hasNext;

    public List<T> safeItems() {
        return items != null ? items : Collections.emptyList();
    }
}
