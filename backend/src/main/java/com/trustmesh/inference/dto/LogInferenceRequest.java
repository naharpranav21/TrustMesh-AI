package com.trustmesh.inference.dto;

public record LogInferenceRequest(
        Long modelVersionId,
        String modelName,
        String modelVersion,
        String versionTag,
        String inputImageHash,
        String inputSha256,
        Double inputBrightnessMean,
        String outputPrediction,
        String prediction,
        Double confidenceScore,
        Double confidence,
        String modelFingerprintUsed,
        String runtimeModelSha256,
        String executionEnv,
        String environment,
        Boolean simulated
) {
}
