package com.trustmesh.dataset.dto;

import java.time.Instant;

public record DatasetVerificationRecordResponse(
        Long id,
        Long datasetId,
        String datasetName,
        String versionTag,
        boolean merkleMatch,
        String expectedMerkleRoot,
        String actualMerkleRoot,
        int unchangedCount,
        int modifiedCount,
        int nearDuplicateCount,
        int renamedCount,
        int duplicateCount,
        int addedCount,
        int deletedCount,
        long processingTimeMs,
        String verifiedBy,
        String summary,
        Instant verifiedAt
) {
}
