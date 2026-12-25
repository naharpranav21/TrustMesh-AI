package com.trustmesh.model.entity;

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
@Table(name = "model_verification_history")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ModelVerificationRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "org_id", nullable = false)
    private Long orgId;

    @Column(nullable = false)
    private Long modelVersionId;

    @Column(nullable = false)
    private String modelName;

    @Column(nullable = false)
    private String modelVersion;

    @Column(nullable = false, length = 64)
    private String registeredFingerprint;

    @Column(nullable = false, length = 64)
    private String observedFingerprint;

    @Column(nullable = false, updatable = false)
    private Instant verificationTimestamp;

    private Long userId;

    @Column(nullable = false)
    private String verifiedBy;

    @Column(nullable = false, length = 32)
    private String verificationResult;

    @Column(nullable = false, length = 32)
    private String approvalStatus;

    private Long incidentId;

    @Column(nullable = false, length = 32)
    @Builder.Default
    private String source = "MANUAL_UPLOAD";

    @PrePersist
    void onCreate() {
        if (verificationTimestamp == null) {
            verificationTimestamp = Instant.now();
        }
        if (source == null || source.isBlank()) {
            source = "MANUAL_UPLOAD";
        }
    }
}
