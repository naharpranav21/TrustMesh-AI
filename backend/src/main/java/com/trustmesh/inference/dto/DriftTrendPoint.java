package com.trustmesh.inference.dto;

import java.time.Instant;

public record DriftTrendPoint(
        Long inferenceId,
        Instant timestamp,
        double confidenceScore,
        double inputBrightnessMean,
        Double zScoreConfidence,
        Double zScoreBrightness,
        String verificationStatus,
        boolean simulated
) {
}
