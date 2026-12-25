package com.trustmesh.dataset.dto;

import java.time.Instant;
import java.util.List;

public record DatasetVerificationResponse(
        Long datasetId,
        String datasetName,
        String versionTag,
        boolean merkleMatch,
        String expectedMerkleRoot,
        String actualMerkleRoot,
        String verifiedBy,
        long processingTimeMs,
        Instant verifiedAt,
        List<FileDiffEntry> files
) {
}
