package com.trustmesh.model.dto;

public record ModelIntegrityResponse(
        Long versionId,
        String modelName,
        String versionTag,
        boolean verified,
        boolean match,
        String status,
        String approvalStatus,
        String expectedSha256,
        String actualSha256,
        String message,
        Long incidentId
) {
}
