package com.trustmesh.provenance.dto;

import java.time.Instant;
import java.util.List;

public record DashboardSummaryResponse(
        long verifiedDatasets,
        long totalDatasets,
        long totalModels,
        long approvedModels,
        long flaggedModels,
        long activeMonitors,
        long totalVerificationChecks,
        long openIncidents,
        long totalInferences,
        long monitoredInferences,
        long tamperAlerts,
        long tamperingAlerts,
        long driftAlerts,
        long driftNotices,
        PipelineHealthMetrics pipelineHealth,
        List<SecurityIncidentResponse> incidents,
        List<VerificationHistoryPoint> verificationHistory,
        List<ModelIntegrityTrendPoint> modelIntegrityTrends,
        List<ActivityTimelineItem> activityTimeline,
        List<MonitorSummaryItem> monitors
) {
    public record PipelineHealthMetrics(
            double datasetMerkleVerificationRate,
            double modelSignatureCoverage,
            double inferenceBaselineStability
    ) {
    }

    public record SecurityIncidentResponse(
            Long id,
            String incidentType,
            String kind,
            String severity,
            String targetEntityType,
            Long targetEntityId,
            String actor,
            String source,
            String title,
            String description,
            String detail,
            boolean resolved,
            String status,
            Instant timestamp
    ) {
    }

    public record VerificationHistoryPoint(
            String label,
            long matches,
            long mismatches,
            Instant timestamp
    ) {
    }

    public record ModelIntegrityTrendPoint(
            Long modelVersionId,
            String modelName,
            String versionTag,
            String approvalStatus,
            long matchCount,
            long mismatchCount,
            Instant lastVerifiedAt
    ) {
    }

    public record ActivityTimelineItem(
            String category,
            String title,
            String detail,
            String status,
            Instant timestamp
    ) {
    }

    public record MonitorSummaryItem(
            Long id,
            String modelName,
            String versionTag,
            String directoryPath,
            String targetFileName,
            String status,
            Instant lastCheckedAt,
            long eventsCount,
            long mismatchCount
    ) {
    }
}
