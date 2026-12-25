package com.trustmesh.monitor.dto;

import java.time.Instant;

public record MonitorStatusResponse(
        Long id,
        Long modelVersionId,
        String modelName,
        String versionTag,
        String directoryPath,
        String targetFileName,
        String status,
        String lastEventSummary,
        Instant lastCheckedAt,
        long eventsCount,
        long mismatchCount,
        String createdBy,
        Instant updatedAt
) {
}
