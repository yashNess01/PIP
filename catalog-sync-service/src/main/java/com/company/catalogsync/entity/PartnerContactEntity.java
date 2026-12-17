package com.company.catalogsync.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

/** JPA mapping of table partner_contact. Column names appear only in the @Column annotations below. */
@Entity
@Table(name = "partner_contact")
@Getter
@Setter
public class PartnerContactEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "partner_id")
    private Long partnerId;

    @Column(name = "name")
    private String name;

    @Column(name = "email")
    private String email;

    @Column(name = "notify_summary")
    private boolean notifySummary;

    @Column(name = "notify_failures")
    private boolean notifyFailures;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}
