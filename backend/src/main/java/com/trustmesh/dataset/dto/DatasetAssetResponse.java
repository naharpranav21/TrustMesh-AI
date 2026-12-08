package com.trustmesh.dataset.dto;

public record DatasetAssetResponse(
        Long id,
        String fileName,
        String sha256Hash,
        String perceptualHash,
        Long fileSize
) {
}
