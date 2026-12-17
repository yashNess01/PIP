package com.company.catalogsync.entity;

import com.company.catalogsync.enums.RunMode;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.TriggerType;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

/** JPA mapping of table sync_run. Column names appear only in the @Column annotations below. */
@Entity
@Table(name = "sync_run")
@Getter
@Setter
public class SyncRunEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "run_uuid", columnDefinition = "char(36)")
    private String runUuid;

    @Column(name = "partner_id")
    private Long partnerId;

    @Column(name = "run_mode")
    private RunMode runMode;

    @Column(name = "trigger_type")
    private TriggerType triggerType;

    @Column(name = "source_type")
    private SourceType sourceType;

    @Column(name = "triggered_by")
    private String triggeredBy;

    @Column(name = "status")
    private RunStatus status;

    @Column(name = "file_name")
    private String fileName;

    @Column(name = "file_size")
    private Long fileSize;

    @Column(name = "file_hash", columnDefinition = "char(64)")
    private String fileHash;

    @Column(name = "raw_location")
    private String rawLocation;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "total_count")
    private int totalCount;

    @Column(name = "valid_count")
    private int validCount;

    @Column(name = "rejected_count")
    private int rejectedCount;

    @Column(name = "inserted_count")
    private int insertedCount;

    @Column(name = "updated_count")
    private int updatedCount;

    @Column(name = "unchanged_count")
    private int unchangedCount;

    @Column(name = "deactivated_count")
    private int deactivatedCount;

    @Column(name = "reject_ratio")
    private BigDecimal rejectRatio;

    @Column(name = "error_code")
    private String errorCode;

    @Column(name = "error_message")
    private String errorMessage;

    @Column(name = "attempt")
    private int attempt;

    @Column(name = "parent_run_id")
    private Long parentRunId;

    @Column(name = "decided_by")
    private String decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "instance_id")
    private String instanceId;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "heartbeat_at")
    private Instant heartbeatAt;

    @Column(name = "finished_at")
    private Instant finishedAt;
}
