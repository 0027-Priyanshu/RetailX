package com.example.retailx;

import com.example.retailx.util.InventoryValidator;

import org.junit.Test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class InventoryValidatorTest {

    private static final String VALID_UUID = "11111111-1111-1111-1111-111111111111";

    @Test
    public void validatesInventoryCreationRules() {
        assertNull(InventoryValidator.validateCreate(
                true, VALID_UUID, VALID_UUID, "25", "5", "10", "2027-06-30", "Aisle-1"
        ));

        assertNotNull(InventoryValidator.validateCreate(
                true, "bad-uuid", VALID_UUID, "25", "5", "10", "", ""
        ));

        assertNotNull(InventoryValidator.validateCreate(
                false, "", VALID_UUID, "10", "12", "5", "", ""
        ));

        assertNotNull(InventoryValidator.validateCreate(
                false, "", VALID_UUID, "-1", "0", "5", "", ""
        ));

        assertNotNull(InventoryValidator.validateCreate(
                false, "", VALID_UUID, "10", "0", "5", "30-06-2027", ""
        ));
    }

    @Test
    public void validatesInventoryPatchRules() {
        assertNotNull(InventoryValidator.validatePatch("", "", "", "", false, "", false));
        assertNull(InventoryValidator.validatePatch("-3", "", "", "", false, "", false));
        assertNull(InventoryValidator.validatePatch("", "", "", "", true, "", false));
        assertNotNull(InventoryValidator.validatePatch("abc", "", "", "", false, "", false));
    }
}
