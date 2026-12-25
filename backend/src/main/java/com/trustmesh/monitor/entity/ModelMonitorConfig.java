package com.trustmesh.monitor.entity;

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
@Table(name = "model_monitors")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ModelMonitorConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "org_id", nullable = false)
    private Long orgId;

    @Column(nullable = false)
    private Long modelVersionId;

    @Column(nullable = false)
    private String modelName;

    @Column(nullable = false, length = 64)
    private String versionTag;

    @Column(nullable = false, length = 1000)
    private String directoryPath;

    @Column(nullable = false)
    private String targetFileName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    @Builder.Default
    private MonitorStatus status = MonitorStatus.STOPPED;

    @Column(length = 1000)
    private String lastEventSummary;

    private Instant lastCheckedAt;

    @Column(nullable = false)
    @Builder.Default
    private long eventsCount = 0L;

    @Column(nullable = false)
    @Builder.Default
    private long mismatchCount = 0L;

    @Column(nullable = false)
    private String createdBy;

    private Long createdByUserId;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = now;
        }
    }
}
