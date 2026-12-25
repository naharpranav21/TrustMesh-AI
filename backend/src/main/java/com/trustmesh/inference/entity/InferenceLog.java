package com.trustmesh.inference.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
@Table(name = "inference_logs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InferenceLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "org_id", nullable = false)
    private Long orgId;

    @Column(name = "created_by_user_id")
    private Long createdByUserId;

    @Column(nullable = false, length = 64)
    private String inputImageHash;

    @Column(nullable = false)
    private Double inputBrightnessMean;

    @Column(nullable = false)
    private String outputPrediction;

    @Column(nullable = false)
    private Double confidenceScore;

    @Column(nullable = false)
    private Long modelVersionId;

    @Column(nullable = false, length = 64)
    private String modelFingerprintUsed;

    @Column(nullable = false)
    private String executionEnv;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private VerificationStatus verificationStatus = VerificationStatus.TRUSTED;

    private Double zScoreConfidence;

    private Double zScoreBrightness;

    private Double psiConfidence;

    private Double psiBrightness;

    @Column(length = 500)
    private String driftReason;

    @Column(nullable = false)
    @Builder.Default
    private boolean simulated = false;

    @Column(nullable = false, updatable = false)
    private Instant timestamp;

    @PrePersist
    void onCreate() {
        if (timestamp == null) {
            timestamp = Instant.now();
        }
        if (verificationStatus == null) {
            verificationStatus = VerificationStatus.TRUSTED;
        }
    }
}
