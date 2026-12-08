package com.trustmesh.model.dto;

public record VerifyModelIntegrityRequest(
        String sha256,
        String actualSha256,
        String sha256Fingerprint
) {
}
