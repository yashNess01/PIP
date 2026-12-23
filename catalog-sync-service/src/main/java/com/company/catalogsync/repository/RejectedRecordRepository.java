package com.company.catalogsync.repository;

import com.company.catalogsync.entity.RejectedRecordEntity;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;

public interface RejectedRecordRepository extends JpaRepository<RejectedRecordEntity, Long>,
        JpaSpecificationExecutor<RejectedRecordEntity> {

    /** All rejects of one run in file order (run summary email and its CSV attachment). */
    List<RejectedRecordEntity> findByRunIdOrderByRowNum(Long runId);

    /** The first rejects of one run in file order (a page), for answers that list only a few rows. */
    List<RejectedRecordEntity> findByRunIdOrderByRowNum(Long runId, Pageable page);
}
