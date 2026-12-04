package com.retailhigh.security;

import com.retailhigh.common.UuidV7Generator;
import com.retailhigh.entity.StoreEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.exception.ForbiddenException;
import com.retailhigh.exception.NotFoundException;
import com.retailhigh.repository.jpa.StoreJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

class StoreAccessGuardTest {

    private StoreJpaRepository storeJpaRepository;
    private StoreAccessGuard guard;

    private UUID activeStoreId;
    private UUID otherStoreId;
    private UUID inactiveStoreId;

    @BeforeEach
    void setUp() {
        storeJpaRepository = Mockito.mock(StoreJpaRepository.class);
        guard = new StoreAccessGuard(storeJpaRepository);

        activeStoreId = UuidV7Generator.generate();
        otherStoreId = UuidV7Generator.generate();
        inactiveStoreId = UuidV7Generator.generate();

        StoreEntity activeStore = Mockito.mock(StoreEntity.class);
        when(activeStore.isActive()).thenReturn(true);
        StoreEntity inactiveStore = Mockito.mock(StoreEntity.class);
        when(inactiveStore.isActive()).thenReturn(false);

        when(storeJpaRepository.existsById(activeStoreId)).thenReturn(true);
        when(storeJpaRepository.existsById(inactiveStoreId)).thenReturn(true);
        when(storeJpaRepository.existsByIdAndActiveTrue(activeStoreId)).thenReturn(true);
        when(storeJpaRepository.existsByIdAndActiveTrue(inactiveStoreId)).thenReturn(false);
        when(storeJpaRepository.findById(activeStoreId)).thenReturn(Optional.of(activeStore));
        when(storeJpaRepository.findById(inactiveStoreId)).thenReturn(Optional.of(inactiveStore));
    }

    @Test
    void adminCanScopeToAnyExistingStoreOrOmit() {
        AuthenticatedUser admin = new AuthenticatedUser(UuidV7Generator.generate(), "a@rh.in", UserRole.ADMIN, null, 1L);

        assertThat(guard.resolveForInventoryList(admin, null)).isNull();
        assertThat(guard.resolveForInventoryList(admin, activeStoreId)).isEqualTo(activeStoreId);
        assertThat(guard.resolveForInventoryItem(admin)).isNull();
        assertThat(guard.resolveForProductAccess(admin, inactiveStoreId)).isEqualTo(inactiveStoreId);

        UUID missing = UuidV7Generator.generate();
        assertThatThrownBy(() -> guard.resolveForProductAccess(admin, missing))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("Store not found");
    }

    @Test
    void managerAndStaffRequireAssignedActiveStoreAndRejectForeignStore() {
        AuthenticatedUser staff = new AuthenticatedUser(UuidV7Generator.generate(), "s@rh.in", UserRole.STAFF, activeStoreId, 1L);
        AuthenticatedUser manager = new AuthenticatedUser(UuidV7Generator.generate(), "m@rh.in", UserRole.STORE_MANAGER, activeStoreId, 1L);

        assertThat(guard.resolveForInventoryList(staff, null)).isEqualTo(activeStoreId);
        assertThat(guard.resolveForInventoryList(manager, activeStoreId)).isEqualTo(activeStoreId);
        assertThat(guard.resolveForProductAccess(staff, null)).isEqualTo(activeStoreId);
        assertThat(guard.resolveForInventoryItem(staff)).isEqualTo(activeStoreId);

        assertThatThrownBy(() -> guard.resolveForProductAccess(staff, otherStoreId))
                .isInstanceOf(ForbiddenException.class)
                .extracting(ex -> ((ForbiddenException) ex).getErrorCode())
                .isEqualTo("STORE_ACCESS_DENIED");

        AuthenticatedUser unassigned = new AuthenticatedUser(UuidV7Generator.generate(), "u@rh.in", UserRole.STAFF, null, 1L);
        assertThatThrownBy(() -> guard.resolveForInventoryList(unassigned, null))
                .isInstanceOf(ForbiddenException.class)
                .extracting(ex -> ((ForbiddenException) ex).getErrorCode())
                .isEqualTo("STORE_NOT_ASSIGNED");

        AuthenticatedUser inactiveAssigned = new AuthenticatedUser(UuidV7Generator.generate(), "i@rh.in", UserRole.STORE_MANAGER, inactiveStoreId, 1L);
        assertThatThrownBy(() -> guard.resolveForProductAccess(inactiveAssigned, null))
                .isInstanceOf(ForbiddenException.class)
                .extracting(ex -> ((ForbiddenException) ex).getErrorCode())
                .isEqualTo("STORE_INACTIVE");
    }

    @Test
    void customerBlockedFromInventoryAndAllowedActiveStoresOnProductsOnly() {
        AuthenticatedUser customer = new AuthenticatedUser(UuidV7Generator.generate(), "c@rh.in", UserRole.CUSTOMER, null, 1L);

        assertThatThrownBy(() -> guard.resolveForInventoryList(customer, activeStoreId))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> guard.resolveForInventoryItem(customer))
                .isInstanceOf(ForbiddenException.class);

        assertThat(guard.resolveForProductAccess(customer, null)).isNull();
        assertThat(guard.resolveForProductAccess(customer, activeStoreId)).isEqualTo(activeStoreId);

        assertThatThrownBy(() -> guard.resolveForProductAccess(customer, inactiveStoreId))
                .isInstanceOf(NotFoundException.class)
                .extracting(ex -> ((NotFoundException) ex).getErrorCode())
                .isEqualTo("STORE_NOT_FOUND");
    }
}
