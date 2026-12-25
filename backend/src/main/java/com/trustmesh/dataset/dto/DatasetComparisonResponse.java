package com.trustmesh.dataset.dto;

import java.util.List;

public record DatasetComparisonResponse(
        Long datasetId,
        String datasetName,
        Long baseVersionId,
        String baseVersionTag,
        String baseMerkleRoot,
        Long targetVersionId,
        String targetVersionTag,
        String targetMerkleRoot,
        boolean merkleMatch,
        long processingTimeMs,
        List<FileDiffEntry> files
) {
}
