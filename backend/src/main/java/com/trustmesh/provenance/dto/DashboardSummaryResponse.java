package com.trustmesh.provenance.dto;

import java.time.Instant;
import java.util.List;

public record DashboardSummaryResponse(
        long verifiedDatasets,
        long totalDatasets,
        long approvedModels,
        long flaggedModels,
        long totalInferences,
        long monitoredInferences,
        long tamperAlerts,
        long tamperingAlerts,
        long driftAlerts,
        long driftNotices,
        PipelineHealthMetrics pipelineHealth,
        List<SecurityIncidentResponse> incidents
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
            Instant timestamp
    ) {
    }
}
