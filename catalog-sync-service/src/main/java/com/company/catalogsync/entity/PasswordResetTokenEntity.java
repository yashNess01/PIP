package com.company.catalogsync.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** JPA mapping of table password_reset_token: one "forgot password" link. Only the SHA-256 of the token is stored. */
@Entity
@Table(name = "password_reset_token")
@Getter
@Setter
public class PasswordResetTokenEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "token_hash", columnDefinition = "char(64)")
    private String tokenHash;

    @Column(name = "expires_at")
    private Instant expiresAt;

    /** Set when the link was used, or when a newer link replaced it. */
    @Column(name = "used_at")
    private Instant usedAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    /** Usable now: not used and not expired. */
    public boolean isUsable(Instant now) {
        return usedAt == null && expiresAt != null && expiresAt.isAfter(now);
    }
}
