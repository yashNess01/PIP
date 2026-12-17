package com.company.catalogsync.repository;

import com.company.catalogsync.entity.NotificationEntity;
import com.company.catalogsync.enums.OutboxStatus;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface NotificationRepository extends JpaRepository<NotificationEntity, Long> {

    List<NotificationEntity> findByStatusAndNextAttemptAtLessThanEqualOrderByIdAsc(OutboxStatus status, Instant now, Pageable page);

    long countByStatus(OutboxStatus status);
}
