package com.company.catalogsync.repository;

import com.company.catalogsync.entity.PartnerContactEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PartnerContactRepository extends JpaRepository<PartnerContactEntity, Long> {

    List<PartnerContactEntity> findByPartnerIdOrderByName(Long partnerId);

    Optional<PartnerContactEntity> findByIdAndPartnerId(Long id, Long partnerId);

    boolean existsByPartnerIdAndEmail(Long partnerId, String email);
}
