package com.company.catalogsync.repository;

import com.company.catalogsync.entity.StagingRecordEntity;
import com.company.catalogsync.entity.StagingRecordId;
import com.company.catalogsync.enums.StagingState;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** Reads of staging_record. Bulk writes and promotion use StagingJdbcRepository. */
public interface StagingRecordRepository extends JpaRepository<StagingRecordEntity, StagingRecordId> {

    long countByIdRunId(Long runId);

    long countByIdRunIdAndState(Long runId, StagingState state);

    Page<StagingRecordEntity> findByIdRunIdOrderByIdRowNum(Long runId, Pageable pageable);
}
