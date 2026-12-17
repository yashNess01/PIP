package com.company.catalogsync.entity;

import com.company.catalogsync.enums.StagingState;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * JPA mapping of table staging_record: the valid rows of a run, waiting for promotion (staging-then-promote).
 * Bulk inserts and the promotion read go through {@code StagingJdbcRepository} for speed; this entity is for
 * reads, tests and admin queries.
 */
@Entity
@Table(name = "staging_record")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StagingRecordEntity {

    @EmbeddedId
    private StagingRecordId id;

    @Column(name = "gtin", columnDefinition = "char(12)")
    private String gtin;

    @Column(name = "partner_sku")
    private String partnerSku;

    /** The canonical product as JSON. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload")
    private String payload;

    @Column(name = "record_hash", columnDefinition = "char(64)")
    private String recordHash;

    @Column(name = "raw_record", columnDefinition = "text")
    private String rawRecord;

    @Column(name = "reject_ref", columnDefinition = "char(36)")
    private String rejectRef;

    @Column(name = "state")
    private StagingState state;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}
