package com.company.catalogsync.entity;

import com.company.catalogsync.enums.ProductStatus;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;

/** JPA mapping of table product. Column names appear only in the @Column annotations below. */
@Entity
@Table(name = "product")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProductEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "public_id", columnDefinition = "char(36)")
    private String publicId;

    @Column(name = "partner_id")
    private Long partnerId;

    @Column(name = "gtin", columnDefinition = "char(12)")
    private String gtin;

    @Column(name = "partner_sku")
    private String partnerSku;

    @Column(name = "name")
    private String name;

    @Column(name = "brand")
    private String brand;

    @Column(name = "category")
    private String category;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Column(name = "mrp")
    private BigDecimal mrp;

    @Column(name = "price")
    private BigDecimal price;

    @Column(name = "currency", columnDefinition = "char(3)")
    private String currency;

    @Column(name = "gst_rate")
    private BigDecimal gstRate;

    @Column(name = "hsn_code")
    private String hsnCode;

    @Column(name = "unit_of_measure")
    private String unitOfMeasure;

    @Column(name = "net_quantity")
    private BigDecimal netQuantity;

    @Column(name = "image_url")
    private String imageUrl;

    @Column(name = "launch_date")
    private LocalDate launchDate;

    @Column(name = "discontinue_date")
    private LocalDate discontinueDate;

    @Column(name = "status")
    private ProductStatus status;

    @Column(name = "inactive_reason")
    private String inactiveReason;

    @Column(name = "record_hash", columnDefinition = "char(64)")
    private String recordHash;

    @Column(name = "first_seen_run_id")
    private Long firstSeenRunId;

    @Column(name = "last_seen_run_id")
    private Long lastSeenRunId;

    @Column(name = "last_changed_run_id")
    private Long lastChangedRunId;

    @Column(name = "deactivated_at")
    private Instant deactivatedAt;

    @Column(name = "version")
    private int version;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;
}
