package com.retailhigh.security;

import com.retailhigh.entity.StoreEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.exception.BadRequestException;
import com.retailhigh.exception.ForbiddenException;
import com.retailhigh.exception.NotFoundException;
import com.retailhigh.exception.UnprocessableEntityException;
import com.retailhigh.repository.jpa.StoreJpaRepository;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

@Component
public class StoreAccessGuard {

    private final StoreJpaRepository storeJpaRepository;

    public StoreAccessGuard(StoreJpaRepository storeJpaRepository) {
        this.storeJpaRepository = storeJpaRepository;
    }

    public UUID resolveForInventoryList(AuthenticatedUser user, UUID requestedStoreId) {
        Objects.requireNonNull(user, "user must not be null");
        return switch (user.role()) {
            case ADMIN -> {
                if (requestedStoreId != null && !storeJpaRepository.existsById(requestedStoreId)) {
                    throw new NotFoundException("STORE_NOT_FOUND", "Store not found");
                }
                yield requestedStoreId;
            }
            case STORE_MANAGER, STAFF -> resolveStaffOrManagerStore(user, requestedStoreId);
            case CUSTOMER -> throw new ForbiddenException("FORBIDDEN", "Customers cannot access inventory");
        };
    }

    public UUID resolveForInventoryCreate(AuthenticatedUser user, UUID requestedStoreId) {
        Objects.requireNonNull(user, "user must not be null");
        return switch (user.role()) {
            case ADMIN -> {
                if (requestedStoreId == null) {
                    throw new BadRequestException("STORE_ID_REQUIRED", "store_id is required when creating inventory as ADMIN");
                }
                StoreEntity store = storeJpaRepository.findById(requestedStoreId)
                        .orElseThrow(() -> new NotFoundException("STORE_NOT_FOUND", "Store not found"));
                if (!store.isActive()) {
                    throw new UnprocessableEntityException("STORE_INACTIVE", "Cannot create inventory for an inactive store");
                }
                yield requestedStoreId;
            }
            case STORE_MANAGER, STAFF -> resolveStaffOrManagerStore(user, requestedStoreId);
            case CUSTOMER -> throw new ForbiddenException("FORBIDDEN", "Customers cannot create inventory");
        };
    }

    public UUID resolveForInventoryItem(AuthenticatedUser user) {
        Objects.requireNonNull(user, "user must not be null");
        return switch (user.role()) {
            case ADMIN -> null;
            case STORE_MANAGER, STAFF -> requireAssignedActiveStore(user);
            case CUSTOMER -> throw new ForbiddenException("FORBIDDEN", "Customers cannot access inventory");
        };
    }

    public UUID resolveForProductAccess(AuthenticatedUser user, UUID requestedStoreId) {
        Objects.requireNonNull(user, "user must not be null");
        return switch (user.role()) {
            case ADMIN -> {
                if (requestedStoreId != null && !storeJpaRepository.existsById(requestedStoreId)) {
                    throw new NotFoundException("STORE_NOT_FOUND", "Store not found");
                }
                yield requestedStoreId;
            }
            case STORE_MANAGER, STAFF -> resolveStaffOrManagerStore(user, requestedStoreId);
            case CUSTOMER -> {
                if (requestedStoreId == null) {
                    yield null;
                }
                if (!storeJpaRepository.existsByIdAndActiveTrue(requestedStoreId)) {
                    throw new NotFoundException("STORE_NOT_FOUND", "Store not found");
                }
                yield requestedStoreId;
            }
        };
    }

    private UUID resolveStaffOrManagerStore(AuthenticatedUser user, UUID requestedStoreId) {
        UUID assignedStoreId = requireAssignedActiveStore(user);
        if (requestedStoreId != null && !requestedStoreId.equals(assignedStoreId)) {
            throw new ForbiddenException("STORE_ACCESS_DENIED", "Access to requested store is denied");
        }
        return assignedStoreId;
    }

    private UUID requireAssignedActiveStore(AuthenticatedUser user) {
        if (user.role() != UserRole.STORE_MANAGER && user.role() != UserRole.STAFF) {
            throw new ForbiddenException("FORBIDDEN", "Invalid role for store scoping");
        }
        UUID assignedStoreId = user.storeId();
        if (assignedStoreId == null) {
            throw new ForbiddenException("STORE_NOT_ASSIGNED", "No store is assigned to this user");
        }
        StoreEntity store = storeJpaRepository.findById(assignedStoreId)
                .orElseThrow(() -> new ForbiddenException("STORE_INACTIVE", "Assigned store is missing or inactive"));
        if (!store.isActive()) {
            throw new ForbiddenException("STORE_INACTIVE", "Assigned store is inactive");
        }
        return assignedStoreId;
    }
}
