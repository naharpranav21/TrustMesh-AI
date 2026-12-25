package com.trustmesh.monitor.dto;

import java.time.Instant;

public record MonitorEventResponse(
        Long id,
        Long monitorId,
        Long modelVersionId,
        String modelName,
        String fileName,
        String eventType,
        String expectedSha256,
        String observedSha256,
        boolean matched,
        Long incidentId,
        String details,
        Instant detectedAt
) {
}
