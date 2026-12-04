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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "products")
public class ProductEntity implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "sku", nullable = false, unique = true, length = 64)
    private String sku;

    @Column(name = "barcode", unique = true, length = 64)
    private String barcode;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Column(name = "brand_id", nullable = false)
    private UUID brandId;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(name = "mrp_paise", nullable = false)
    private int mrpPaise;

    @Column(name = "selling_price_paise", nullable = false)
    private int sellingPricePaise;

    @Column(name = "gst_bps", nullable = false, columnDefinition = "smallint")
    private short gstBps;

    @Column(name = "unit_label", nullable = false, length = 40)
    private String unitLabel;

    @Column(name = "pack_size", precision = 10, scale = 3)
    private BigDecimal packSize;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Transient
    private boolean isNew = true;

    protected ProductEntity() {
    }

    public ProductEntity(
            String sku,
            String barcode,
            String name,
            String description,
            UUID brandId,
            UUID categoryId,
            int mrpPaise,
            int sellingPricePaise,
            short gstBps,
            String unitLabel,
            BigDecimal packSize,
            boolean active
    ) {
        this.id = UuidV7Generator.generate();
        this.sku = Objects.requireNonNull(sku, "sku must not be null");
        this.barcode = barcode;
        this.name = Objects.requireNonNull(name, "name must not be null");
        this.description = description;
        this.brandId = Objects.requireNonNull(brandId, "brandId must not be null");
        this.categoryId = Objects.requireNonNull(categoryId, "categoryId must not be null");
        this.mrpPaise = mrpPaise;
        this.sellingPricePaise = sellingPricePaise;
        this.gstBps = gstBps;
        this.unitLabel = Objects.requireNonNull(unitLabel, "unitLabel must not be null");
        this.packSize = packSize;
        this.active = active;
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

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = Objects.requireNonNull(sku, "sku must not be null");
    }

    public String getBarcode() {
        return barcode;
    }

    public void setBarcode(String barcode) {
        this.barcode = barcode;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = Objects.requireNonNull(name, "name must not be null");
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public UUID getBrandId() {
        return brandId;
    }

    public void setBrandId(UUID brandId) {
        this.brandId = Objects.requireNonNull(brandId, "brandId must not be null");
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = Objects.requireNonNull(categoryId, "categoryId must not be null");
    }

    public int getMrpPaise() {
        return mrpPaise;
    }

    public void setMrpPaise(int mrpPaise) {
        this.mrpPaise = mrpPaise;
    }

    public int getSellingPricePaise() {
        return sellingPricePaise;
    }

    public void setSellingPricePaise(int sellingPricePaise) {
        this.sellingPricePaise = sellingPricePaise;
    }

    public short getGstBps() {
        return gstBps;
    }

    public void setGstBps(short gstBps) {
        this.gstBps = gstBps;
    }

    public String getUnitLabel() {
        return unitLabel;
    }

    public void setUnitLabel(String unitLabel) {
        this.unitLabel = Objects.requireNonNull(unitLabel, "unitLabel must not be null");
    }

    public BigDecimal getPackSize() {
        return packSize;
    }

    public void setPackSize(BigDecimal packSize) {
        this.packSize = packSize;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
