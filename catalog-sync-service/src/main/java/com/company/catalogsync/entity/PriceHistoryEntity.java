package com.company.catalogsync.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

/** JPA mapping of table product_price_history. Column names appear only in the @Column annotations below. */
@Entity
@Table(name = "product_price_history")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PriceHistoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "product_id")
    private Long productId;

    @Column(name = "run_id")
    private Long runId;

    @Column(name = "old_mrp")
    private BigDecimal oldMrp;

    @Column(name = "new_mrp")
    private BigDecimal newMrp;

    @Column(name = "old_price")
    private BigDecimal oldPrice;

    @Column(name = "new_price")
    private BigDecimal newPrice;

    @Column(name = "changed_at")
    private Instant changedAt;
}
