package com.company.catalogsync.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * JPA mapping of table ingested_file: the content hash of every file that was loaded (or quarantined) for a
 * partner, used to refuse the same file twice (409 DUPLICATE_FILE). Rows are written by
 * {@code RunJdbcRepository.recordIngestedFile} with INSERT IGNORE so two instances cannot both claim a file.
 */
@Entity
@Table(name = "ingested_file")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IngestedFileEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "partner_id")
    private Long partnerId;

    @Column(name = "file_hash", columnDefinition = "char(64)")
    private String fileHash;

    @Column(name = "file_name")
    private String fileName;

    @Column(name = "run_id")
    private Long runId;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}
