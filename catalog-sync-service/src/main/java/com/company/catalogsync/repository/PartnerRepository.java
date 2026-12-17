package com.company.catalogsync.repository;

import com.company.catalogsync.entity.PartnerEntity;
import com.company.catalogsync.enums.SourceType;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PartnerRepository extends JpaRepository<PartnerEntity, Long> {

    Optional<PartnerEntity> findByCode(String code);

    boolean existsByCode(String code);

    List<PartnerEntity> findByEnabledTrueAndSourceTypeIn(List<SourceType> sourceTypes);
}
