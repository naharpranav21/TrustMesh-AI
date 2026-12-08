package com.trustmesh.dataset.dto;

public record FileDiffEntry(
        String fileName,
        DiffCategory category,
        String expectedHash,
        String actualHash,
        Integer dHashDistance,
        String detail
) {
}
