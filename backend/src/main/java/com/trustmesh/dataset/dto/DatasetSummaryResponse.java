package com.trustmesh.dataset.dto;

import java.time.Instant;

public record DatasetSummaryResponse(
        Long id,
        String name,
        int versionCount,
        String latestMerkleRoot,
        String contributor,
        String status,
        Instant updatedAt
) {
}
