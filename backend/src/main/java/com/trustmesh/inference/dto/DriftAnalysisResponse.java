package com.trustmesh.inference.dto;

import java.time.Instant;
import java.util.List;

public record DriftAnalysisResponse(
        Long orgId,
        Long modelVersionId,
        String modelName,
        String modelVersion,
        int baselineSampleCount,
        int totalSamplesAnalyzed,
        int driftEventsInWindow,
        double confidenceMean,
        double confidenceStdDev,
        double brightnessMean,
        double brightnessStdDev,
        double psiConfidence10,
        double psiConfidence20,
        double psiBrightness10,
        double psiBrightness20,
        double psi_10,
        double psi_20,
        double driftVelocityPerHour,
        double zScoreThreshold,
        double moderateThreshold,
        double criticalThreshold,
        Double hoursToModerateBreach,
        Double hoursToCriticalBreach,
        String status,
        String summary,
        Instant calculatedAt,
        List<DriftTrendPoint> trend
) {
}
