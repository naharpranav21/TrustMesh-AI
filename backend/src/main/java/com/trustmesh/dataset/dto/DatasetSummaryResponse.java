package com.trustmesh.dataset.dto;

import java.time.Instant;
import java.util.List;

public record DatasetSummaryResponse(
        Long id,
        String name,
        int versionCount,
        String latestMerkleRoot,
        String contributor,
        String status,
        Instant updatedAt,
        String sourceClaim,
        String verificationStatus,
        String verificationSummary,
        List<CitationDto> citations,
        List<RejectedFileDto> rejectedFiles
) {
}
