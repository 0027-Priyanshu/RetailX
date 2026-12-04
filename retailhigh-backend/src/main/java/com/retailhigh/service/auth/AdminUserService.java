package com.retailhigh.service.auth;

import com.retailhigh.common.PatchField;
import com.retailhigh.dto.CreateUserRequest;
import com.retailhigh.dto.UpdateUserRequest;
import com.retailhigh.dto.UserResponse;
import com.retailhigh.entity.UserEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.exception.BadRequestException;
import com.retailhigh.exception.ConflictException;
import com.retailhigh.exception.NotFoundException;
import com.retailhigh.exception.UnprocessableEntityException;
import com.retailhigh.repository.jdbc.RefreshTokenSessionJdbcRepository;
import com.retailhigh.repository.jpa.StoreJpaRepository;
import com.retailhigh.repository.jpa.UserJpaRepository;
import com.retailhigh.security.PasswordHashingService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
public class AdminUserService {

    private static final String ADMIN_REVOKED_REASON = "ADMIN_REVOKED";

    private final UserJpaRepository userJpaRepository;
    private final StoreJpaRepository storeJpaRepository;
    private final RefreshTokenSessionJdbcRepository refreshTokenSessionRepository;
    private final PasswordHashingService passwordHashingService;

    public AdminUserService(
            UserJpaRepository userJpaRepository,
            StoreJpaRepository storeJpaRepository,
            RefreshTokenSessionJdbcRepository refreshTokenSessionRepository,
            PasswordHashingService passwordHashingService
    ) {
        this.userJpaRepository = userJpaRepository;
        this.storeJpaRepository = storeJpaRepository;
        this.refreshTokenSessionRepository = refreshTokenSessionRepository;
        this.passwordHashingService = passwordHashingService;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UserResponse createUser(CreateUserRequest request) {
        String normalizedEmail = request.email().trim();
        String normalizedName = request.fullName().trim();
        if (normalizedName.isEmpty()) {
            throw new BadRequestException("VALIDATION_ERROR", "full_name must not be blank");
        }

        validateRoleAndStore(request.role(), request.storeId(), true);

        if (userJpaRepository.findByEmailIgnoreCase(normalizedEmail).isPresent()) {
            throw new ConflictException("DUPLICATE_EMAIL", "A user with this email already exists");
        }

        String passwordHash = passwordHashingService.hash(request.password());
        UserEntity user = new UserEntity(
                normalizedEmail,
                normalizedName,
                passwordHash,
                request.role(),
                request.storeId()
        );

        try {
            UserEntity saved = userJpaRepository.saveAndFlush(user);
            return UserResponse.from(saved);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("DUPLICATE_EMAIL", "A user with this email already exists");
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UserResponse updateUser(UUID userId, UpdateUserRequest request) {
        if (!request.hasAnyField()) {
            throw new BadRequestException("VALIDATION_ERROR", "At least one field must be provided for update");
        }

        UserEntity user = userJpaRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "User not found"));

        UserRole previousRole = user.getRole();
        UUID previousStoreId = user.getStoreId();
        boolean previousActive = user.isActive();

        if (request.fullName().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "full_name cannot be null");
        }
        if (request.fullName() instanceof PatchField.Value<String> nameVal) {
            String trimmed = nameVal.value().trim();
            if (trimmed.isEmpty() || trimmed.length() > 150) {
                throw new BadRequestException("VALIDATION_ERROR", "full_name must be between 1 and 150 non-blank characters");
            }
            user.setFullName(trimmed);
        }

        if (request.role().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "role cannot be null");
        }
        UserRole newRole = switch (request.role()) {
            case PatchField.Value<UserRole> v -> v.value();
            case PatchField.Omitted<UserRole> ignored -> previousRole;
            case PatchField.Null<UserRole> ignored -> throw new BadRequestException("VALIDATION_ERROR", "role cannot be null");
        };

        UUID newStoreId = switch (request.storeId()) {
            case PatchField.Value<UUID> v -> v.value();
            case PatchField.Null<UUID> ignored -> null;
            case PatchField.Omitted<UUID> ignored -> previousStoreId;
        };

        boolean validateNewStore = request.storeId() instanceof PatchField.Value<UUID>;
        validateRoleAndStore(newRole, newStoreId, validateNewStore);

        if (request.isActive().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "is_active cannot be null");
        }
        boolean newActive = switch (request.isActive()) {
            case PatchField.Value<Boolean> v -> v.value();
            case PatchField.Omitted<Boolean> ignored -> previousActive;
            case PatchField.Null<Boolean> ignored -> throw new BadRequestException("VALIDATION_ERROR", "is_active cannot be null");
        };

        user.setRole(newRole);
        user.setStoreId(newStoreId);
        user.setActive(newActive);

        boolean securityStateChanged = previousRole != newRole
                || !Objects.equals(previousStoreId, newStoreId)
                || (previousActive && !newActive);

        if (securityStateChanged) {
            user.setTokenVersion(user.getTokenVersion() + 1L);
            refreshTokenSessionRepository.revokeAllActiveSessionsForUser(user.getId(), ADMIN_REVOKED_REASON);
        }

        UserEntity saved = userJpaRepository.saveAndFlush(user);
        return UserResponse.from(saved);
    }

    private void validateRoleAndStore(UserRole role, UUID storeId, boolean checkStoreActive) {
        if ((role == UserRole.ADMIN || role == UserRole.CUSTOMER) && storeId != null) {
            throw new BadRequestException("VALIDATION_ERROR", "store_id must be null for " + role + " users");
        }
        if (storeId != null && checkStoreActive && !storeJpaRepository.existsByIdAndActiveTrue(storeId)) {
            throw new UnprocessableEntityException("INVALID_STORE", "Referenced store does not exist or is inactive");
        }
    }
}
