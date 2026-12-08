package com.trustmesh.provenance.dto;

import java.time.Instant;

public record ProvenanceTraceResponse(
        Long inferenceId,
        InferenceEventTrace inferenceEvent,
        ModelArtifactTrace modelArtifact,
        TrainingDatasetTrace trainingDataset,
        AttributionTrace attribution
) {
    public record InferenceEventTrace(
            String predictionLabel,
            Double confidenceScore,
            String executionHost,
            String verificationStatus,
            Instant timestamp,
            String note
    ) {
    }

    public record ModelArtifactTrace(
            String modelName,
            String modelVersion,
            String expectedSha256,
            String runtimeSha256,
            boolean hashMatch,
            String approvalStatus
    ) {
    }

    public record TrainingDatasetTrace(
            String datasetName,
            String datasetVersion,
            String merkleRoot
    ) {
    }

    public record AttributionTrace(
            String datasetContributor,
            String modelContributor
    ) {
    }
}
