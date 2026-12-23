package com.trustmesh.dataset.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record SourceVerificationResponse(
        @JsonProperty("overall_verified")
        boolean overallVerified,
        @JsonProperty("verification_summary")
        String verificationSummary,
        List<CitationDto> citations,
        @JsonProperty("verified_files")
        List<String> verifiedFiles,
        @JsonProperty("rejected_files")
        List<RejectedFileDto> rejectedFiles
) {
}
