package com.company.catalogsync.repository;

import com.company.catalogsync.entity.IngestedFileEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** Reads of ingested_file. The claim itself is an INSERT IGNORE in RunJdbcRepository (race-safe across instances). */
public interface IngestedFileRepository extends JpaRepository<IngestedFileEntity, Long> {

    Optional<IngestedFileEntity> findByPartnerIdAndFileHash(Long partnerId, String fileHash);

    List<IngestedFileEntity> findByRunId(Long runId);
}
