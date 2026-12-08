package com.trustmesh.model.dto;

import java.time.Instant;

public record ModelVersionResponse(
        Long id,
        Long modelId,
        String modelName,
        String name,
        String versionTag,
        Long trainingDatasetVersionId,
        String trainingDatasetVersion,
        String trainingDatasetName,
        String trainingDatasetMerkleRoot,
        String trainingDatasetContributor,
        String sha256Fingerprint,
        String sha256,
        boolean signatureVerified,
        boolean rsaVerified,
        String rsaStatusLabel,
        String architectureMeta,
        String contributor,
        String approvalStatus,
        String status,
        Instant createdAt
) {
}
