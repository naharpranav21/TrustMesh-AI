package com.trustmesh.model.dto;

public record RegisterModelRequest(
        String modelName,
        String name,
        String versionTag,
        Long trainingDatasetVersionId,
        String trainingDatasetVersion,
        String datasetVersion,
        String sha256Fingerprint,
        String sha256,
        String digitalSignature,
        String publicKeyPem,
        String architectureMeta,
        String contributor
) {
}
