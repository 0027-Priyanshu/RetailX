package com.retailhigh.service.store;

import com.retailhigh.common.PatchField;
import com.retailhigh.dto.PagedResponse;
import com.retailhigh.dto.StoreDtos.CreateStoreRequest;
import com.retailhigh.dto.StoreDtos.StoreResponse;
import com.retailhigh.dto.StoreDtos.UpdateStoreRequest;
import com.retailhigh.entity.StoreEntity;
import com.retailhigh.exception.BadRequestException;
import com.retailhigh.exception.ConflictException;
import com.retailhigh.exception.NotFoundException;
import com.retailhigh.repository.jdbc.StoreJdbcRepository;
import com.retailhigh.repository.jpa.StoreJpaRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class StoreService {

    private static final Pattern PINCODE_PATTERN = Pattern.compile("^[1-9][0-9]{5}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final StoreJpaRepository storeJpaRepository;
    private final StoreJdbcRepository storeJdbcRepository;

    public StoreService(StoreJpaRepository storeJpaRepository, StoreJdbcRepository storeJdbcRepository) {
        this.storeJpaRepository = storeJpaRepository;
        this.storeJdbcRepository = storeJdbcRepository;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StoreResponse createStore(CreateStoreRequest request) {
        String code = normalizeNonBlank(request.code(), "code", 32);
        String name = normalizeNonBlank(request.name(), "name", 150);
        String phone = normalizeNonBlank(request.phone(), "phone", 20);
        String email = normalizeNullableEmail(request.email());
        String addressLine1 = normalizeNonBlank(request.addressLine1(), "address_line1", 200);
        String addressLine2 = normalizeNullableText(request.addressLine2(), "address_line2", 200);
        String landmark = normalizeNullableText(request.landmark(), "landmark", 150);
        String locality = normalizeNonBlank(request.locality(), "locality", 120);
        String city = normalizeNonBlank(request.city(), "city", 100);
        String district = normalizeNonBlank(request.district(), "district", 100);
        String state = normalizeNonBlank(request.state(), "state", 100);
        String pincode = normalizePincode(request.pincode());
        String timezone = normalizeTimezone(request.timezone());
        boolean active = request.isActive() == null || request.isActive();

        if (storeJpaRepository.existsByCode(code)) {
            throw new ConflictException("DUPLICATE_STORE_CODE", "A store with this code already exists");
        }

        StoreEntity entity = new StoreEntity(
                code,
                name,
                phone,
                email,
                addressLine1,
                addressLine2,
                landmark,
                locality,
                city,
                district,
                state,
                pincode
        );
        entity.setTimezone(timezone);
        entity.setActive(active);

        try {
            return StoreResponse.from(storeJpaRepository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException ex) {
            throw mapIntegrityException(ex);
        }
    }

    public PagedResponse<StoreResponse> listStores(
            Boolean activeOnly,
            String city,
            String q,
            String sort,
            String dir,
            int limit,
            String cursor
    ) {
        return storeJdbcRepository.listStores(activeOnly, city, q, sort, dir, limit, cursor);
    }

    @Transactional(readOnly = true)
    public StoreResponse getStore(UUID storeId) {
        StoreEntity entity = storeJpaRepository.findById(storeId)
                .orElseThrow(() -> new NotFoundException("STORE_NOT_FOUND", "Store not found"));
        return StoreResponse.from(entity);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StoreResponse updateStore(UUID storeId, UpdateStoreRequest request) {
        if (request == null || !request.hasAnyField()) {
            throw new BadRequestException("VALIDATION_ERROR", "At least one field must be provided for update");
        }

        StoreEntity entity = storeJpaRepository.findById(storeId)
                .orElseThrow(() -> new NotFoundException("STORE_NOT_FOUND", "Store not found"));

        if (request.code().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "code cannot be null");
        }
        if (request.code() instanceof PatchField.Value<String> codeVal) {
            String newCode = normalizeNonBlank(codeVal.value(), "code", 32);
            if (!Objects.equals(entity.getCode(), newCode) && storeJpaRepository.existsByCode(newCode)) {
                throw new ConflictException("DUPLICATE_STORE_CODE", "A store with this code already exists");
            }
            entity.setCode(newCode);
        }

        if (request.name().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "name cannot be null");
        }
        if (request.name() instanceof PatchField.Value<String> nameVal) {
            entity.setName(normalizeNonBlank(nameVal.value(), "name", 150));
        }

        if (request.phone().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "phone cannot be null");
        }
        if (request.phone() instanceof PatchField.Value<String> phoneVal) {
            entity.setPhone(normalizeNonBlank(phoneVal.value(), "phone", 20));
        }

        if (request.email().isNull()) {
            entity.setEmail(null);
        } else if (request.email() instanceof PatchField.Value<String> emailVal) {
            entity.setEmail(normalizeNullableEmail(emailVal.value()));
        }

        if (request.addressLine1().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "address_line1 cannot be null");
        }
        if (request.addressLine1() instanceof PatchField.Value<String> addr1Val) {
            entity.setAddressLine1(normalizeNonBlank(addr1Val.value(), "address_line1", 200));
        }

        if (request.addressLine2().isNull()) {
            entity.setAddressLine2(null);
        } else if (request.addressLine2() instanceof PatchField.Value<String> addr2Val) {
            entity.setAddressLine2(normalizeNullableText(addr2Val.value(), "address_line2", 200));
        }

        if (request.landmark().isNull()) {
            entity.setLandmark(null);
        } else if (request.landmark() instanceof PatchField.Value<String> landmarkVal) {
            entity.setLandmark(normalizeNullableText(landmarkVal.value(), "landmark", 150));
        }

        if (request.locality().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "locality cannot be null");
        }
        if (request.locality() instanceof PatchField.Value<String> localityVal) {
            entity.setLocality(normalizeNonBlank(localityVal.value(), "locality", 120));
        }

        if (request.city().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "city cannot be null");
        }
        if (request.city() instanceof PatchField.Value<String> cityVal) {
            entity.setCity(normalizeNonBlank(cityVal.value(), "city", 100));
        }

        if (request.district().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "district cannot be null");
        }
        if (request.district() instanceof PatchField.Value<String> districtVal) {
            entity.setDistrict(normalizeNonBlank(districtVal.value(), "district", 100));
        }

        if (request.state().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "state cannot be null");
        }
        if (request.state() instanceof PatchField.Value<String> stateVal) {
            entity.setState(normalizeNonBlank(stateVal.value(), "state", 100));
        }

        if (request.pincode().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "pincode cannot be null");
        }
        if (request.pincode() instanceof PatchField.Value<String> pincodeVal) {
            entity.setPincode(normalizePincode(pincodeVal.value()));
        }

        if (request.timezone().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "timezone cannot be null");
        }
        if (request.timezone() instanceof PatchField.Value<String> tzVal) {
            entity.setTimezone(normalizeTimezone(tzVal.value()));
        }

        if (request.isActive().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "is_active cannot be null");
        }
        if (request.isActive() instanceof PatchField.Value<Boolean> activeVal) {
            entity.setActive(activeVal.value());
        }

        try {
            return StoreResponse.from(storeJpaRepository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException ex) {
            throw mapIntegrityException(ex);
        }
    }

    private static RuntimeException mapIntegrityException(DataIntegrityViolationException ex) {
        String msg = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
        if (msg.contains("stores_code_key") || msg.contains("duplicate key")) {
            return new ConflictException("DUPLICATE_STORE_CODE", "A store with this code already exists");
        }
        return new BadRequestException("VALIDATION_ERROR", "Store payload violates database constraints");
    }

    private static String normalizeNonBlank(String raw, String field, int maxLen) {
        if (raw == null) {
            throw new BadRequestException("VALIDATION_ERROR", field + " is required");
        }
        String trimmed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC);
        if (trimmed.isEmpty() || trimmed.length() > maxLen) {
            throw new BadRequestException("VALIDATION_ERROR", field + " must be between 1 and " + maxLen + " characters");
        }
        return trimmed;
    }

    private static String normalizeNullableText(String raw, String field, int maxLen) {
        if (raw == null) {
            return null;
        }
        String trimmed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC);
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLen) {
            throw new BadRequestException("VALIDATION_ERROR", field + " must not exceed " + maxLen + " characters");
        }
        return trimmed;
    }

    private static String normalizeNullableEmail(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 254 || !EMAIL_PATTERN.matcher(trimmed).matches()) {
            throw new BadRequestException("VALIDATION_ERROR", "email must be a valid email address");
        }
        return trimmed;
    }

    private static String normalizePincode(String raw) {
        if (raw == null) {
            throw new BadRequestException("VALIDATION_ERROR", "pincode is required");
        }
        String trimmed = raw.trim();
        if (!PINCODE_PATTERN.matcher(trimmed).matches()) {
            throw new BadRequestException("VALIDATION_ERROR", "pincode must be a valid 6-digit Indian pincode");
        }
        return trimmed;
    }

    private static String normalizeTimezone(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Asia/Kolkata";
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 64) {
            throw new BadRequestException("VALIDATION_ERROR", "timezone must not exceed 64 characters");
        }
        try {
            ZoneId.of(trimmed);
            return trimmed;
        } catch (DateTimeException ex) {
            throw new BadRequestException("VALIDATION_ERROR", "Invalid timezone: " + trimmed);
        }
    }
}
