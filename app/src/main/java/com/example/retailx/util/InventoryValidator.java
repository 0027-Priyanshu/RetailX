package com.example.retailx.util;

import java.util.regex.Pattern;

public final class InventoryValidator {

    private static final Pattern ISO_DATE_PATTERN = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern UUID_PATTERN = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    );

    private InventoryValidator() {
    }

    public static String validateCreate(
            boolean storeRequired,
            String storeId,
            String productId,
            String quantityOnHandRaw,
            String reservedQuantityRaw,
            String reorderThresholdRaw,
            String expiryDateRaw,
            String aisleLocationRaw
    ) {
        if (storeRequired) {
            if (isBlank(storeId) || !isValidUuid(storeId.trim())) {
                return "A valid store_id UUID is required.";
            }
        } else if (!isBlank(storeId) && !isValidUuid(storeId.trim())) {
            return "store_id must be a valid UUID.";
        }

        if (isBlank(productId) || !isValidUuid(productId.trim())) {
            return "A valid product_id UUID is required.";
        }

        Integer qtyOnHand = parseNonNegativeInt(quantityOnHandRaw);
        if (qtyOnHand == null) {
            return "Quantity on hand must be a non-negative whole number.";
        }

        int reserved = 0;
        if (!isBlank(reservedQuantityRaw)) {
            Integer parsedReserved = parseNonNegativeInt(reservedQuantityRaw);
            if (parsedReserved == null) {
                return "Reserved quantity must be a non-negative whole number.";
            }
            reserved = parsedReserved;
        }

        if (reserved > qtyOnHand) {
            return "Reserved quantity cannot exceed quantity on hand.";
        }

        if (!isBlank(reorderThresholdRaw)) {
            Integer parsedReorder = parseNonNegativeInt(reorderThresholdRaw);
            if (parsedReorder == null) {
                return "Reorder threshold must be a non-negative whole number.";
            }
        }

        if (!isBlank(expiryDateRaw) && !ISO_DATE_PATTERN.matcher(expiryDateRaw.trim()).matches()) {
            return "Expiry date must use YYYY-MM-DD format.";
        }

        if (aisleLocationRaw != null && aisleLocationRaw.trim().length() > 64) {
            return "Aisle location must not exceed 64 characters.";
        }

        return null;
    }

    public static String validatePatch(
            String qtyDeltaRaw,
            String reservedDeltaRaw,
            String reorderRaw,
            String expiryDateRaw,
            boolean clearExpiry,
            String aisleLocationRaw,
            boolean clearAisle
    ) {
        boolean hasQty = !isBlank(qtyDeltaRaw);
        boolean hasRes = !isBlank(reservedDeltaRaw);
        boolean hasReorder = !isBlank(reorderRaw);
        boolean hasExpiry = clearExpiry || !isBlank(expiryDateRaw);
        boolean hasAisle = clearAisle || !isBlank(aisleLocationRaw);

        if (!hasQty && !hasRes && !hasReorder && !hasExpiry && !hasAisle) {
            return "Provide at least one field to update.";
        }
        if (hasQty && parseSignedInt(qtyDeltaRaw) == null) {
            return "Quantity delta must be a valid whole number.";
        }
        if (hasRes && parseSignedInt(reservedDeltaRaw) == null) {
            return "Reserved delta must be a valid whole number.";
        }
        if (hasReorder && parseNonNegativeInt(reorderRaw) == null) {
            return "Reorder threshold must be a non-negative whole number.";
        }
        if (!clearExpiry && !isBlank(expiryDateRaw) && !ISO_DATE_PATTERN.matcher(expiryDateRaw.trim()).matches()) {
            return "Expiry date must use YYYY-MM-DD format.";
        }
        if (!clearAisle && aisleLocationRaw != null && aisleLocationRaw.trim().length() > 64) {
            return "Aisle location must not exceed 64 characters.";
        }
        return null;
    }

    public static Integer parseNonNegativeInt(String raw) {
        Integer val = parseSignedInt(raw);
        if (val == null || val < 0) {
            return null;
        }
        return val;
    }

    public static Integer parseSignedInt(String raw) {
        if (isBlank(raw)) {
            return null;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public static boolean isValidUuid(String raw) {
        return raw != null && UUID_PATTERN.matcher(raw.trim()).matches();
    }

    public static boolean isBlank(String raw) {
        return raw == null || raw.trim().isEmpty();
    }
}
