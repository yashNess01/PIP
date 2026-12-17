package com.company.catalogsync.entity;

import com.company.catalogsync.enums.ApiAuthType;
import com.company.catalogsync.enums.ApiPagination;
import com.company.catalogsync.enums.FeedType;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.SummaryMode;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/** JPA mapping of table partner. Column names appear only in the @Column annotations below. */
@Entity
@Table(name = "partner")
@Getter
@Setter
@NoArgsConstructor   // public: partners are created through POST /api/v1/partners
public class PartnerEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "code")
    private String code;

    @Column(name = "name")
    private String name;

    @Column(name = "feed_type")
    private FeedType feedType;

    @Column(name = "source_type")
    private SourceType sourceType;

    @Column(name = "api_base_url")
    private String apiBaseUrl;

    @Column(name = "api_pagination")
    private ApiPagination apiPagination;

    @Column(name = "api_page_size")
    private int apiPageSize;

    @Column(name = "api_auth_type")
    private ApiAuthType apiAuthType;

    @Column(name = "api_secret_ref")
    private String apiSecretRef;

    @Column(name = "reject_threshold_pct")
    private BigDecimal rejectThresholdPct;

    @Column(name = "deactivation_guard_pct")
    private BigDecimal deactivationGuardPct;

    @Column(name = "summary_mode")
    private SummaryMode summaryMode;

    @Column(name = "enabled")
    private boolean enabled;

    @Version
    @Column(name = "version")
    private int version;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    @Column(name = "updated_by")
    private String updatedBy;
}
