package com.company.catalogsync.entity;

import com.company.catalogsync.enums.Resolution;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

/** JPA mapping of table rejected_record. Column names appear only in the @Column annotations below. */
@Entity
@Table(name = "rejected_record")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RejectedRecordEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "reject_ref", columnDefinition = "char(36)")
    private String rejectRef;

    @Column(name = "run_id")
    private Long runId;

    @Column(name = "partner_id")
    private Long partnerId;

    @Column(name = "row_num")
    private int rowNum;

    @Column(name = "gtin")
    private String gtin;

    @Column(name = "partner_sku")
    private String partnerSku;

    @Column(name = "primary_reason_code")
    private String primaryReasonCode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "reasons")
    private String reasons;

    @Column(name = "raw_record", columnDefinition = "text")
    private String rawRecord;

    @Column(name = "resolution")
    private Resolution resolution;

    @Column(name = "resolved_by_run_id")
    private Long resolvedByRunId;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "previous_reject_id")
    private Long previousRejectId;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}
