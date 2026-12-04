package com.retailhigh.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.retailhigh.common.PatchField;
import com.retailhigh.config.TimeConfig;
import com.retailhigh.entity.StoreEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class StoreDtos {

    private StoreDtos() {
    }

    @Schema(description = "Create store payload (ADMIN only)")
    public record CreateStoreRequest(
            @NotBlank(message = "code is required")
            @Size(max = 32, message = "code must not exceed 32 characters")
            @Schema(example = "BLR-IND-01")
            String code,

            @NotBlank(message = "name is required")
            @Size(max = 150, message = "name must not exceed 150 characters")
            @Schema(example = "Retailhigh Indiranagar Flagship")
            String name,

            @NotBlank(message = "phone is required")
            @Size(max = 20, message = "phone must not exceed 20 characters")
            @Schema(example = "+918041234567")
            String phone,

            @Email(message = "email must be a valid email address")
            @Size(max = 254, message = "email must not exceed 254 characters")
            @Schema(example = "indiranagar@retailhigh.in")
            String email,

            @JsonProperty("address_line1")
            @NotBlank(message = "address_line1 is required")
            @Size(max = 200, message = "address_line1 must not exceed 200 characters")
            @Schema(example = "100 Feet Road, HAL 2nd Stage")
            String addressLine1,

            @JsonProperty("address_line2")
            @Size(max = 200, message = "address_line2 must not exceed 200 characters")
            String addressLine2,

            @Size(max = 150, message = "landmark must not exceed 150 characters")
            String landmark,

            @NotBlank(message = "locality is required")
            @Size(max = 120, message = "locality must not exceed 120 characters")
            @Schema(example = "Indiranagar")
            String locality,

            @NotBlank(message = "city is required")
            @Size(max = 100, message = "city must not exceed 100 characters")
            @Schema(example = "Bengaluru")
            String city,

            @NotBlank(message = "district is required")
            @Size(max = 100, message = "district must not exceed 100 characters")
            @Schema(example = "Bengaluru Urban")
            String district,

            @NotBlank(message = "state is required")
            @Size(max = 100, message = "state must not exceed 100 characters")
            @Schema(example = "Karnataka")
            String state,

            @NotBlank(message = "pincode is required")
            @Pattern(regexp = "^[1-9][0-9]{5}$", message = "pincode must be a valid 6-digit Indian pincode")
            @Schema(example = "560038")
            String pincode,

            @Size(max = 64, message = "timezone must not exceed 64 characters")
            @Schema(example = "Asia/Kolkata")
            String timezone,

            @JsonProperty("is_active")
            Boolean isActive
    ) {
    }

    @Schema(description = "Partial store update payload (ADMIN only)")
    public record UpdateStoreRequest(
            @Schema(description = "Unique store code", nullable = true)
            PatchField<String> code,
            @Schema(description = "Store display name", nullable = true)
            PatchField<String> name,
            @Schema(description = "Contact phone number", nullable = true)
            PatchField<String> phone,
            @Schema(description = "Store email or null to clear", nullable = true)
            PatchField<String> email,
            @JsonProperty("address_line1")
            @Schema(description = "Primary address line", nullable = true)
            PatchField<String> addressLine1,
            @JsonProperty("address_line2")
            @Schema(description = "Secondary address line or null to clear", nullable = true)
            PatchField<String> addressLine2,
            @Schema(description = "Landmark or null to clear", nullable = true)
            PatchField<String> landmark,
            @Schema(description = "Locality", nullable = true)
            PatchField<String> locality,
            @Schema(description = "City", nullable = true)
            PatchField<String> city,
            @Schema(description = "District", nullable = true)
            PatchField<String> district,
            @Schema(description = "State", nullable = true)
            PatchField<String> state,
            @Schema(description = "6-digit Indian pincode", nullable = true)
            PatchField<String> pincode,
            @Schema(description = "IANA timezone ID (e.g. Asia/Kolkata)", nullable = true)
            PatchField<String> timezone,
            @JsonProperty("is_active")
            @Schema(description = "Active status flag", nullable = true)
            PatchField<Boolean> isActive
    ) {
        public UpdateStoreRequest {
            code = PatchField.orOmitted(code);
            name = PatchField.orOmitted(name);
            phone = PatchField.orOmitted(phone);
            email = PatchField.orOmitted(email);
            addressLine1 = PatchField.orOmitted(addressLine1);
            addressLine2 = PatchField.orOmitted(addressLine2);
            landmark = PatchField.orOmitted(landmark);
            locality = PatchField.orOmitted(locality);
            city = PatchField.orOmitted(city);
            district = PatchField.orOmitted(district);
            state = PatchField.orOmitted(state);
            pincode = PatchField.orOmitted(pincode);
            timezone = PatchField.orOmitted(timezone);
            isActive = PatchField.orOmitted(isActive);
        }

        public boolean hasAnyField() {
            return code.isPresent()
                    || name.isPresent()
                    || phone.isPresent()
                    || email.isPresent()
                    || addressLine1.isPresent()
                    || addressLine2.isPresent()
                    || landmark.isPresent()
                    || locality.isPresent()
                    || city.isPresent()
                    || district.isPresent()
                    || state.isPresent()
                    || pincode.isPresent()
                    || timezone.isPresent()
                    || isActive.isPresent();
        }
    }

    @Schema(description = "Store resource")
    public record StoreResponse(
            UUID id,
            String code,
            String name,
            String phone,
            String email,
            @JsonProperty("address_line1")
            String addressLine1,
            @JsonProperty("address_line2")
            String addressLine2,
            String landmark,
            String locality,
            String city,
            String district,
            String state,
            String pincode,
            String timezone,
            @JsonProperty("is_active")
            boolean isActive,
            @JsonProperty("created_at")
            @Schema(description = "IST ISO-8601 timestamp", example = "2026-12-02T15:30:00+05:30")
            String createdAt,
            @JsonProperty("updated_at")
            @Schema(description = "IST ISO-8601 timestamp", example = "2026-12-02T15:30:00+05:30")
            String updatedAt
    ) {
        public static StoreResponse from(StoreEntity entity) {
            return new StoreResponse(
                    entity.getId(),
                    entity.getCode(),
                    entity.getName(),
                    entity.getPhone(),
                    entity.getEmail(),
                    entity.getAddressLine1(),
                    entity.getAddressLine2(),
                    entity.getLandmark(),
                    entity.getLocality(),
                    entity.getCity(),
                    entity.getDistrict(),
                    entity.getState(),
                    entity.getPincode(),
                    entity.getTimezone(),
                    entity.isActive(),
                    TimeConfig.formatIst(entity.getCreatedAt()),
                    TimeConfig.formatIst(entity.getUpdatedAt())
            );
        }
    }
}
