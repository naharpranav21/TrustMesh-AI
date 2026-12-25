package com.trustmesh.incident.dto;

import java.time.Instant;

public record IncidentResponse(
        Long id,
        String category,
        String severity,
        String affectedEntityType,
        Long affectedEntityId,
        String affectedEntityName,
        Instant detectionTimestamp,
        String title,
        String reason,
        String recommendedAction,
        String status,
        Instant resolutionTimestamp,
        String resolvedBy,
        String resolutionNotes,
        String actor,
        boolean resolved,
        String datasetName,
        String datasetVersion,
        String expectedMerkleRoot,
        String observedMerkleRoot,
        String affectedFilenames,
        String expectedSha256List,
        String observedSha256List,
        Integer modifiedCount,
        Integer addedCount,
        Integer deletedCount,
        Integer renamedCount
) {
}
