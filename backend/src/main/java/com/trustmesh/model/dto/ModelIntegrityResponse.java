package com.trustmesh.model.dto;

import java.time.Instant;

public record ModelIntegrityResponse(
        Long verificationId,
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
        Long incidentId,
        Instant verificationTimestamp
) {
}
