package com.trustmesh.provenance.entity;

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
import java.util.Locale;

@Entity
@Table(name = "security_incidents")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SecurityIncident {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "org_id", nullable = false)
    private Long orgId;

    @Column(name = "created_by_user_id")
    private Long createdByUserId;

    @Column(nullable = false)
    private String incidentType;

    @Column(nullable = false)
    @Builder.Default
    private String severity = "HIGH";

    @Column(nullable = false)
    private String targetEntityType;

    private Long targetEntityId;

    @Column(nullable = false)
    private String actor;

    @Column(nullable = false)
    private String title;

    @Column(length = 1000)
    private String description;

    @Column(length = 500)
    private String recommendedAction;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    @Builder.Default
    private IncidentStatus status = IncidentStatus.OPEN;

    @Column(nullable = false)
    @Builder.Default
    private boolean resolved = false;

    @Column(nullable = false, updatable = false)
    private Instant timestamp;

    private Instant resolutionTimestamp;

    private String resolvedBy;

    @Column(length = 1000)
    private String resolutionNotes;

    @Column(length = 255)
    private String datasetName;

    @Column(length = 64)
    private String datasetVersion;

    @Column(length = 64)
    private String expectedMerkleRoot;

    @Column(length = 64)
    private String observedMerkleRoot;

    @Column(length = 2000)
    private String affectedFilenames;

    @Column(length = 4000)
    private String expectedSha256List;

    @Column(length = 4000)
    private String observedSha256List;

    private Integer modifiedCount;

    private Integer addedCount;

    private Integer deletedCount;

    private Integer renamedCount;

    @Column(length = 64)
    private String mismatchFingerprint;

    @PrePersist
    void onCreate() {
        if (timestamp == null) {
            timestamp = Instant.now();
        }
        if (severity == null || severity.isBlank()) {
            severity = "HIGH";
        }
        if (actor == null || actor.isBlank()) {
            actor = "system";
        }
        if (status == null) {
            status = resolved ? IncidentStatus.RESOLVED : IncidentStatus.OPEN;
        }
        if (resolved && status == IncidentStatus.OPEN) {
            status = IncidentStatus.RESOLVED;
        }
        if (status == IncidentStatus.RESOLVED) {
            resolved = true;
            if (resolutionTimestamp == null) {
                resolutionTimestamp = timestamp;
            }
            if (resolvedBy == null || resolvedBy.isBlank()) {
                resolvedBy = actor;
            }
        }
        if (recommendedAction == null || recommendedAction.isBlank()) {
            recommendedAction = defaultRecommendedAction(incidentType);
        }
    }

    private static String defaultRecommendedAction(String type) {
        String upper = type != null ? type.toUpperCase(Locale.ROOT) : "";
        if (upper.contains("TAMPER")) {
            return "Quarantine affected artifact, verify SHA-256 against signed baseline, and restore approved version.";
        }
        if (upper.contains("DRIFT")) {
            return "Review PSI/Z-score distribution shift and evaluate model recalibration or retraining.";
        }
        if (upper.contains("UNVERIFIED")) {
            return "Provide a dataset claim backed by approved authoritative repositories and re-upload.";
        }
        return "Audit event details and verify affected pipeline artifacts.";
    }
}
