package com.company.catalogsync.repository;

import com.company.catalogsync.entity.PriceHistoryEntity;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PriceHistoryRepository extends JpaRepository<PriceHistoryEntity, Long> {

    Page<PriceHistoryEntity> findByProductIdOrderByChangedAtDesc(Long productId, Pageable pageable);
}
