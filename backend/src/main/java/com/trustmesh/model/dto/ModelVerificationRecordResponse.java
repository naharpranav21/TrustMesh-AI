package com.trustmesh.model.dto;

import java.time.Instant;

public record ModelVerificationRecordResponse(
        Long verificationId,
        Long modelVersionId,
        String modelName,
        String modelVersion,
        String registeredFingerprint,
        String observedFingerprint,
        Instant verificationTimestamp,
        Long userId,
        String verifiedBy,
        String verificationResult,
        String approvalStatus,
        Long incidentId,
        String source
) {
}
