package com.trustmesh.monitor.entity;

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
@Table(name = "model_monitor_events")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ModelMonitorEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "org_id", nullable = false)
    private Long orgId;

    @Column(nullable = false)
    private Long monitorId;

    @Column(nullable = false)
    private Long modelVersionId;

    @Column(nullable = false)
    private String modelName;

    @Column(nullable = false)
    private String fileName;

    @Column(nullable = false, length = 32)
    private String eventType;

    @Column(length = 64)
    private String expectedSha256;

    @Column(length = 64)
    private String observedSha256;

    @Column(nullable = false)
    private boolean matched;

    private Long incidentId;

    @Column(length = 1000)
    private String details;

    @Column(nullable = false, updatable = false)
    private Instant detectedAt;

    @PrePersist
    void onCreate() {
        if (detectedAt == null) {
            detectedAt = Instant.now();
        }
    }
}
