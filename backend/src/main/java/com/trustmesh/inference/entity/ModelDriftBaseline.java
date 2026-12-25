package com.trustmesh.inference.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(
        name = "model_drift_baselines",
        uniqueConstraints = @UniqueConstraint(columnNames = {"org_id", "model_version_id"})
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ModelDriftBaseline {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "org_id", nullable = false)
    private Long orgId;

    @Column(name = "model_version_id", nullable = false)
    private Long modelVersionId;

    @Column(nullable = false)
    private int baselineSampleCount;

    @Column(nullable = false)
    private double confidenceMean;

    @Column(nullable = false)
    private double confidenceStdDev;

    @Column(nullable = false)
    private double brightnessMean;

    @Column(nullable = false)
    private double brightnessStdDev;

    @Column(nullable = false)
    private double psiConfidence10;

    @Column(nullable = false)
    private double psiConfidence20;

    @Column(nullable = false)
    private double psiBrightness10;

    @Column(nullable = false)
    private double psiBrightness20;

    @Column(nullable = false)
    private double driftVelocityPerHour;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(nullable = false)
    private Instant updatedAt;
}
