package com.company.catalogsync.repository;

import com.company.catalogsync.entity.ApiClientEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ApiClientRepository extends JpaRepository<ApiClientEntity, Long> {

    @Query("select c from ApiClientEntity c where c.keyHash = :hash or c.secondaryKeyHash = :hash")
    Optional<ApiClientEntity> findByAnyKeyHash(@Param("hash") String hash);

    Optional<ApiClientEntity> findByClientId(String clientId);

    /** Clients whose previous (rotated-out) key is past its grace period, or has no expiry recorded. */
    @Query("select c from ApiClientEntity c where c.secondaryKeyHash is not null "
            + "and (c.secondaryKeyExpiresAt is null or c.secondaryKeyExpiresAt < :now)")
    List<ApiClientEntity> findExpiredPreviousKeys(@Param("now") Instant now);

    @Modifying
    @Query("update ApiClientEntity c set c.lastUsedAt = :now where c.id = :id")
    void touch(@Param("id") Long id, @Param("now") Instant now);
}
