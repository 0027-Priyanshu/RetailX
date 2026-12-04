package com.retailhigh.entity;

import com.retailhigh.common.UuidV7Generator;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "inventory")
public class InventoryEntity implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "quantity_on_hand", nullable = false)
    private int quantityOnHand;

    @Column(name = "reserved_quantity", nullable = false)
    private int reservedQuantity;

    @Column(name = "available_quantity", insertable = false, updatable = false)
    private int availableQuantity;

    @Column(name = "reorder_threshold", nullable = false)
    private int reorderThreshold = 10;

    @Column(name = "expiry_date")
    private LocalDate expiryDate;

    @Column(name = "aisle_location", length = 64)
    private String aisleLocation;

    @Column(name = "version", nullable = false)
    private long version = 0L;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Transient
    private boolean isNew = true;

    protected InventoryEntity() {
    }

    public InventoryEntity(
            UUID storeId,
            UUID productId,
            int quantityOnHand,
            int reservedQuantity,
            int reorderThreshold,
            LocalDate expiryDate,
            String aisleLocation
    ) {
        this.id = UuidV7Generator.generate();
        this.storeId = Objects.requireNonNull(storeId, "storeId must not be null");
        this.productId = Objects.requireNonNull(productId, "productId must not be null");
        this.quantityOnHand = quantityOnHand;
        this.reservedQuantity = reservedQuantity;
        this.availableQuantity = quantityOnHand - reservedQuantity;
        this.reorderThreshold = reorderThreshold;
        this.expiryDate = expiryDate;
        this.aisleLocation = aisleLocation;
    }

    @PrePersist
    void onCreate() {
        if (this.id == null) {
            this.id = UuidV7Generator.generate();
        }
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    @PostPersist
    @PostLoad
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public UUID getStoreId() {
        return storeId;
    }

    public UUID getProductId() {
        return productId;
    }

    public int getQuantityOnHand() {
        return quantityOnHand;
    }

    public int getReservedQuantity() {
        return reservedQuantity;
    }

    public int getAvailableQuantity() {
        return availableQuantity;
    }

    public int getReorderThreshold() {
        return reorderThreshold;
    }

    public LocalDate getExpiryDate() {
        return expiryDate;
    }

    public String getAisleLocation() {
        return aisleLocation;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
