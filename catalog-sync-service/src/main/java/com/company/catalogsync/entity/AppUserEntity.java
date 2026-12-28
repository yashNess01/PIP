package com.company.catalogsync.entity;

import com.company.catalogsync.enums.Role;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** JPA mapping of table app_user: a person who logs in with email + password. Only the BCrypt hash is stored. */
@Entity
@Table(name = "app_user")
@Getter
@Setter
public class AppUserEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "email")
    private String email;

    @Column(name = "name")
    private String name;

    @Column(name = "password_hash")
    private String passwordHash;

    @Column(name = "role")
    private Role role;

    @Column(name = "partner_id")
    private Long partnerId;

    @Column(name = "enabled")
    private boolean enabled;

    /** True after an admin set a temporary password: the user must choose their own before logging in. */
    @Column(name = "must_change_password")
    private boolean mustChangePassword;

    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    /** Set by logout: tokens issued before this time are refused. */
    @Column(name = "tokens_valid_after")
    private Instant tokensValidAfter;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by")
    private String createdBy;
}
