package com.company.catalogsync.entity;

import com.company.catalogsync.enums.Role;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

/** JPA mapping of table api_client. Column names appear only in the @Column annotations below. */
@Entity
@Table(name = "api_client")
@Getter
@Setter
public class ApiClientEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "client_id")
    private String clientId;

    @Column(name = "name")
    private String name;

    @Column(name = "key_hash", columnDefinition = "char(64)")
    private String keyHash;

    /** The previous key after a rotation; accepted only until {@link #secondaryKeyExpiresAt}. */
    @Column(name = "secondary_key_hash", columnDefinition = "char(64)")
    private String secondaryKeyHash;

    @Column(name = "secondary_key_expires_at")
    private Instant secondaryKeyExpiresAt;

    @Column(name = "role")
    private Role role;

    @Column(name = "partner_id")
    private Long partnerId;

    @Column(name = "enabled")
    private boolean enabled;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by")
    private String createdBy;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    /** Whether this key hash may be used now: the current key, or the previous key until its rotation grace ends. */
    public boolean acceptsKeyHash(String hash, Instant now) {
        if (hash == null) {
            return false;
        }
        if (hash.equals(keyHash)) {
            return true;
        }
        return hash.equals(secondaryKeyHash) && secondaryKeyExpiresAt != null && secondaryKeyExpiresAt.isAfter(now);
    }

    /** True when the hash is the previous key and its grace period is over. */
    public boolean isExpiredPreviousKey(String hash, Instant now) {
        return hash != null && hash.equals(secondaryKeyHash) && !acceptsKeyHash(hash, now);
    }
}
