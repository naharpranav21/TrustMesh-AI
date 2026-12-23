package com.trustmesh.dataset.dto;

import java.time.Instant;
import java.util.List;

public record DatasetVersionResponse(
        Long id,
        Integer versionNumber,
        String versionTag,
        String merkleRoot,
        String contributor,
        int assetCount,
        Instant createdAt,
        List<DatasetAssetResponse> assets,
        String sourceClaim,
        String verificationStatus,
        String verificationSummary,
        List<CitationDto> citations
) {
}
