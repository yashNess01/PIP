package com.company.catalogsync.entity;

import com.company.catalogsync.enums.RuleLevel;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

/** JPA mapping of table reason_code. Column names appear only in the @Column annotations below. */
@Entity
@Table(name = "reason_code")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReasonCodeEntity {

    @Id
    @Column(name = "code")
    private String code;

    @Column(name = "rule_level")
    private RuleLevel ruleLevel;

    @Column(name = "field_name")
    private String fieldName;

    @Column(name = "description")
    private String description;

    @Column(name = "partner_action")
    private String partnerAction;

    @Column(name = "run_outcome")
    private String runOutcome;
}
