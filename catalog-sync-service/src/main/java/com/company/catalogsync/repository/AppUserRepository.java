package com.company.catalogsync.repository;

import com.company.catalogsync.entity.AppUserEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUserEntity, Long> {

    /** Emails are stored lower case; the column collation also compares without case. */
    Optional<AppUserEntity> findByEmail(String email);
}
