package com.example.retailx;

import com.example.retailx.data.model.PagedResponse;
import com.example.retailx.data.model.ProductModels.ProductResponse;
import com.example.retailx.data.network.NetworkClient;
import com.example.retailx.util.CurrencyFormatter;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import org.junit.Test;

import java.lang.reflect.Type;
import java.math.BigDecimal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ProductModelParsingTest {

    private final Gson gson = NetworkClient.createGson();

    @Test
    public void parsesPagedProductResponseWithStoreAvailability() {
        String json = "{"
                + "\"items\":[{"
                + "  \"id\":\"33333333-3333-3333-3333-333333333333\","
                + "  \"sku\":\"AMUL-MILK-1L\","
                + "  \"barcode\":\"8901262010016\","
                + "  \"name\":\"Amul Taaza Toned Milk\","
                + "  \"brand_name\":\"Amul\","
                + "  \"category_name\":\"Dairy\","
                + "  \"mrp_paise\":6000,"
                + "  \"selling_price_paise\":5400,"
                + "  \"gst_bps\":500,"
                + "  \"unit_label\":\"L\","
                + "  \"pack_size\":1.000,"
                + "  \"is_active\":true,"
                + "  \"store_availability\":{"
                + "    \"store_id\":\"22222222-2222-2222-2222-222222222222\","
                + "    \"in_stock\":true,"
                + "    \"available_quantity\":18,"
                + "    \"expiry_date\":null"
                + "  }"
                + "}],"
                + "\"next_cursor\":\"cursor-page-2\","
                + "\"has_next\":true"
                + "}";

        Type type = new TypeToken<PagedResponse<ProductResponse>>() {}.getType();
        PagedResponse<ProductResponse> page = gson.fromJson(json, type);

        assertNotNull(page);
        assertTrue(page.hasNext);
        assertEquals("cursor-page-2", page.nextCursor);
        assertEquals(1, page.safeItems().size());

        ProductResponse p = page.safeItems().get(0);
        assertEquals("AMUL-MILK-1L", p.sku);
        assertEquals(0, new BigDecimal("1.0").compareTo(p.packSize));
        assertNotNull(p.storeAvailability);
        assertTrue(p.storeAvailability.inStock);
        assertEquals(18, p.storeAvailability.availableQuantity);
        assertNull(p.storeAvailability.expiryDate);

        assertEquals("₹54.00", CurrencyFormatter.formatPaise(p.sellingPricePaise));
        assertEquals("5% GST", CurrencyFormatter.formatGstBps(p.gstBps));
    }
}
