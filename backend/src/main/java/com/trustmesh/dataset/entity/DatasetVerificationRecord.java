package com.trustmesh.dataset.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "dataset_verification_history")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DatasetVerificationRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "org_id", nullable = false)
    private Long orgId;

    @Column(nullable = false)
    private Long datasetId;

    @Column(nullable = false)
    private String datasetName;

    @Column(nullable = false, length = 64)
    private String versionTag;

    @Column(nullable = false)
    private boolean merkleMatch;

    @Column(nullable = false, length = 64)
    private String expectedMerkleRoot;

    @Column(nullable = false, length = 64)
    private String actualMerkleRoot;

    @Column(nullable = false)
    private int unchangedCount;

    @Column(nullable = false)
    private int modifiedCount;

    @Column(nullable = false)
    private int nearDuplicateCount;

    @Column(nullable = false)
    private int renamedCount;

    @Column(nullable = false)
    private int duplicateCount;

    @Column(nullable = false)
    private int addedCount;

    @Column(nullable = false)
    private int deletedCount;

    @Column(nullable = false)
    private long processingTimeMs;

    @Column(nullable = false)
    private String verifiedBy;

    @Column(length = 4000)
    private String summary;

    @Column(nullable = false, updatable = false)
    private Instant verifiedAt;

    @PrePersist
    void onCreate() {
        if (verifiedAt == null) {
            verifiedAt = Instant.now();
        }
    }
}
