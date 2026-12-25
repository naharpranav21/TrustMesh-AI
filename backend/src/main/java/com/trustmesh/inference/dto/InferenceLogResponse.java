package com.trustmesh.inference.dto;

import java.time.Instant;

public record InferenceLogResponse(
        Long id,
        Instant timestamp,
        Long modelVersionId,
        String modelName,
        String modelVersion,
        String inputImageHash,
        String inputSha256,
        Double inputBrightnessMean,
        String outputPrediction,
        String prediction,
        Double confidenceScore,
        Double confidence,
        String executionEnv,
        String environment,
        String verificationStatus,
        String status,
        String expectedModelSha256,
        String runtimeModelSha256,
        String datasetName,
        String datasetVersion,
        String datasetContributor,
        String modelContributor,
        Double zScoreConfidence,
        Double zScoreBrightness,
        Double psiConfidence,
        Double psiBrightness,
        String driftReason,
        boolean simulated
) {
}
