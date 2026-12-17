package com.company.catalogsync.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** Primary key of staging_record: (run_id, row_num). A key class, so equals/hashCode are required here. */
@Embeddable
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class StagingRecordId implements Serializable {

    @Column(name = "run_id")
    private Long runId;

    @Column(name = "row_num")
    private int rowNum;
}
