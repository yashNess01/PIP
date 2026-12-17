package com.company.catalogsync.repository;

import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.enums.RunMode;
import com.company.catalogsync.enums.RunStatus;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SyncRunRepository extends JpaRepository<SyncRunEntity, Long>, JpaSpecificationExecutor<SyncRunEntity> {

    Optional<SyncRunEntity> findByRunUuid(String runUuid);

    Optional<SyncRunEntity> findByPartnerIdAndIdempotencyKey(Long partnerId, String idempotencyKey);

    Optional<SyncRunEntity> findFirstByPartnerIdAndStatusAndRunModeOrderByStartedAtDesc(Long partnerId, RunStatus status, RunMode mode);

    List<SyncRunEntity> findByStatusAndHeartbeatAtBefore(RunStatus status, Instant before);

    boolean existsByParentRunId(Long parentRunId);

    /** Whether another file of the partner was loaded after this moment. */
    boolean existsByPartnerIdAndRunModeAndStatusInAndFinishedAtAfter(Long partnerId, RunMode mode, Collection<RunStatus> statuses, Instant after);

    @Query("""
            select r from SyncRunEntity r
            where r.status = :status and r.errorCode = :errorCode and r.attempt = 1
              and r.finishedAt < :before and r.finishedAt > :notBefore
              and not exists (select c.id from SyncRunEntity c where c.parentRunId = r.id)
            """)
    List<SyncRunEntity> findAutoRetryCandidates(@Param("status") RunStatus status, @Param("errorCode") String errorCode,
                                                @Param("before") Instant before, @Param("notBefore") Instant notBefore);
}
