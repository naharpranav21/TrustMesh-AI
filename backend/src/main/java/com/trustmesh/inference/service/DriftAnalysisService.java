package com.trustmesh.inference.service;

import com.trustmesh.auth.security.TenantContext;
import com.trustmesh.inference.dto.DriftAnalysisResponse;
import com.trustmesh.inference.dto.DriftTrendPoint;
import com.trustmesh.inference.entity.InferenceLog;
import com.trustmesh.inference.entity.ModelDriftBaseline;
import com.trustmesh.inference.entity.VerificationStatus;
import com.trustmesh.inference.repository.InferenceLogRepository;
import com.trustmesh.inference.repository.ModelDriftBaselineRepository;
import com.trustmesh.model.entity.ModelVersion;
import com.trustmesh.model.repository.ModelVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class DriftAnalysisService {

    public static final double DRIFT_SIGMA_THRESHOLD = 2.5;
    public static final int MIN_BASELINE_SAMPLES = 3;
    public static final double CONFIDENCE_ZERO_STD_DELTA = 0.15;
    public static final double BRIGHTNESS_ZERO_STD_DELTA = 25.0;
    public static final double PSI_MODERATE_THRESHOLD = 0.10;
    public static final double PSI_CRITICAL_THRESHOLD = 0.25;

    private static final double[] CONFIDENCE_CUTOFFS = {0.65, 0.80, 0.90};
    private static final double[] BRIGHTNESS_CUTOFFS = {85.0, 140.0, 190.0};
    private static final double EPSILON = 1e-4;

    private final InferenceLogRepository inferenceLogRepository;
    private final ModelDriftBaselineRepository baselineRepository;
    private final ModelVersionRepository modelVersionRepository;

    @Transactional
    public DriftEvaluation evaluateCandidate(
            Long orgId,
            Long modelVersionId,
            double candidateConfidence,
            double candidateBrightness
    ) {
        List<InferenceLog> trustedBaseline = inferenceLogRepository
                .findTop30ByOrgIdAndModelVersionIdAndVerificationStatusOrderByTimestampDesc(
                        orgId,
                        modelVersionId,
                        VerificationStatus.TRUSTED
                );

        List<Double> baseConfs = extractFinite(trustedBaseline.stream().map(InferenceLog::getConfidenceScore).toList());
        List<Double> baseBrights = extractFinite(trustedBaseline.stream().map(InferenceLog::getInputBrightnessMean).toList());

        double confMean = computeMean(baseConfs);
        double confStd = computeStdDev(baseConfs, confMean);
        double brightMean = computeMean(baseBrights);
        double brightStd = computeStdDev(baseBrights, brightMean);

        double zConf = computeZScore(candidateConfidence, confMean, confStd, baseConfs.size(), CONFIDENCE_ZERO_STD_DELTA);
        double zBright = computeZScore(candidateBrightness, brightMean, brightStd, baseBrights.size(), BRIGHTNESS_ZERO_STD_DELTA);

        boolean confidenceDrift = isOutlier(candidateConfidence, confMean, confStd, baseConfs.size(), CONFIDENCE_ZERO_STD_DELTA);
        boolean brightnessDrift = isOutlier(candidateBrightness, brightMean, brightStd, baseBrights.size(), BRIGHTNESS_ZERO_STD_DELTA);
        boolean driftDetected = confidenceDrift || brightnessDrift;

        List<InferenceLog> allLogs = inferenceLogRepository.findByOrgIdAndModelVersionIdOrderByTimestampDesc(orgId, modelVersionId);
        List<Double> windowConfs = new ArrayList<>();
        windowConfs.add(candidateConfidence);
        allLogs.stream().limit(19).map(InferenceLog::getConfidenceScore).filter(DriftAnalysisService::isFinite).forEach(windowConfs::add);

        List<Double> windowBrights = new ArrayList<>();
        windowBrights.add(candidateBrightness);
        allLogs.stream().limit(19).map(InferenceLog::getInputBrightnessMean).filter(DriftAnalysisService::isFinite).forEach(windowBrights::add);

        double psiConf10 = computePsiFromValues(baseConfs, windowConfs.subList(0, Math.min(10, windowConfs.size())), CONFIDENCE_CUTOFFS);
        double psiConf20 = computePsiFromValues(baseConfs, windowConfs, CONFIDENCE_CUTOFFS);
        double psiBright10 = computePsiFromValues(baseBrights, windowBrights.subList(0, Math.min(10, windowBrights.size())), BRIGHTNESS_CUTOFFS);
        double psiBright20 = computePsiFromValues(baseBrights, windowBrights, BRIGHTNESS_CUTOFFS);

        int driftCount = (int) allLogs.stream().limit(20)
                .filter(l -> l.getVerificationStatus() == VerificationStatus.DRIFT_DETECTED)
                .count() + (driftDetected ? 1 : 0);
        double velocity = round4(Math.max(0.0, (psiConf10 - psiConf20) * 1.5 + driftCount * 0.012));
        String status = resolvePsiStatus(baseConfs.size(), psiConf10);

        saveOrUpdateBaseline(
                orgId,
                modelVersionId,
                baseConfs.size(),
                confMean,
                confStd,
                brightMean,
                brightStd,
                psiConf10,
                psiConf20,
                psiBright10,
                psiBright20,
                velocity,
                status
        );

        String reason = buildEvaluationReason(
                baseConfs.size(),
                confidenceDrift,
                brightnessDrift,
                candidateConfidence,
                confMean,
                confStd,
                zConf,
                candidateBrightness,
                brightMean,
                brightStd,
                zBright,
                psiConf10
        );

        return new DriftEvaluation(
                driftDetected,
                round4(confMean),
                round4(confStd),
                round4(brightMean),
                round4(brightStd),
                round4(zConf),
                round4(zBright),
                round4(psiConf10),
                round4(psiConf20),
                round4(psiBright10),
                round4(psiBright20),
                reason
        );
    }

    @Transactional
    public DriftAnalysisResponse analyzeOrgModelDrift(Long requestedModelVersionId, String requestedVersionTag) {
        Long orgId = TenantContext.requireOrgId();
        ModelVersion targetModel = resolveModel(orgId, requestedModelVersionId, requestedVersionTag);
        if (targetModel == null) {
            return new DriftAnalysisResponse(
                    orgId,
                    null,
                    "No Models Registered",
                    "—",
                    0,
                    0,
                    0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    DRIFT_SIGMA_THRESHOLD,
                    PSI_MODERATE_THRESHOLD,
                    PSI_CRITICAL_THRESHOLD,
                    null,
                    null,
                    "INSUFFICIENT_DATA",
                    "Register a model and log inference telemetry to compute baseline drift metrics.",
                    Instant.now(),
                    List.of()
            );
        }

        List<InferenceLog> allLogs = inferenceLogRepository.findByOrgIdAndModelVersionIdOrderByTimestampDesc(orgId, targetModel.getId());
        List<InferenceLog> trustedBaseline = inferenceLogRepository
                .findTop30ByOrgIdAndModelVersionIdAndVerificationStatusOrderByTimestampDesc(
                        orgId,
                        targetModel.getId(),
                        VerificationStatus.TRUSTED
                );

        List<Double> baseConfs = extractFinite(trustedBaseline.stream().map(InferenceLog::getConfidenceScore).toList());
        List<Double> baseBrights = extractFinite(trustedBaseline.stream().map(InferenceLog::getInputBrightnessMean).toList());

        double confMean = computeMean(baseConfs);
        double confStd = computeStdDev(baseConfs, confMean);
        double brightMean = computeMean(baseBrights);
        double brightStd = computeStdDev(baseBrights, brightMean);

        List<Double> recent20Confs = extractFinite(allLogs.stream().limit(20).map(InferenceLog::getConfidenceScore).toList());
        List<Double> recent10Confs = recent20Confs.subList(0, Math.min(10, recent20Confs.size()));
        List<Double> recent20Brights = extractFinite(allLogs.stream().limit(20).map(InferenceLog::getInputBrightnessMean).toList());
        List<Double> recent10Brights = recent20Brights.subList(0, Math.min(10, recent20Brights.size()));

        double psiConf10 = computePsiFromValues(baseConfs, recent10Confs, CONFIDENCE_CUTOFFS);
        double psiConf20 = computePsiFromValues(baseConfs, recent20Confs, CONFIDENCE_CUTOFFS);
        double psiBright10 = computePsiFromValues(baseBrights, recent10Brights, BRIGHTNESS_CUTOFFS);
        double psiBright20 = computePsiFromValues(baseBrights, recent20Brights, BRIGHTNESS_CUTOFFS);

        int driftCount = (int) allLogs.stream().limit(20)
                .filter(l -> l.getVerificationStatus() == VerificationStatus.DRIFT_DETECTED)
                .count();
        double velocity = round4(Math.max(0.0, (psiConf10 - psiConf20) * 1.5 + driftCount * 0.012));

        Double etaMod = estimateHoursToBreach(psiConf10, velocity, PSI_MODERATE_THRESHOLD);
        Double etaCrit = estimateHoursToBreach(psiConf10, velocity, PSI_CRITICAL_THRESHOLD);
        String status = resolvePsiStatus(baseConfs.size(), psiConf10);

        saveOrUpdateBaseline(
                orgId,
                targetModel.getId(),
                baseConfs.size(),
                confMean,
                confStd,
                brightMean,
                brightStd,
                psiConf10,
                psiConf20,
                psiBright10,
                psiBright20,
                velocity,
                status
        );

        List<DriftTrendPoint> trend = allLogs.stream()
                .limit(30)
                .sorted(Comparator.comparing(InferenceLog::getTimestamp))
                .map(log -> new DriftTrendPoint(
                        log.getId(),
                        log.getTimestamp(),
                        round4(log.getConfidenceScore()),
                        round4(log.getInputBrightnessMean()),
                        log.getZScoreConfidence() != null
                                ? log.getZScoreConfidence()
                                : round4(computeZScore(log.getConfidenceScore(), confMean, confStd, baseConfs.size(), CONFIDENCE_ZERO_STD_DELTA)),
                        log.getZScoreBrightness() != null
                                ? log.getZScoreBrightness()
                                : round4(computeZScore(log.getInputBrightnessMean(), brightMean, brightStd, baseBrights.size(), BRIGHTNESS_ZERO_STD_DELTA)),
                        log.getVerificationStatus().name(),
                        log.isSimulated()
                ))
                .toList();

        String summary = buildAnalysisSummary(
                targetModel,
                baseConfs.size(),
                allLogs.size(),
                confMean,
                confStd,
                brightMean,
                brightStd,
                psiConf10,
                psiConf20,
                status
        );

        return new DriftAnalysisResponse(
                orgId,
                targetModel.getId(),
                targetModel.getModelName(),
                targetModel.getVersionTag(),
                baseConfs.size(),
                allLogs.size(),
                driftCount,
                round4(confMean),
                round4(confStd),
                round4(brightMean),
                round4(brightStd),
                round4(psiConf10),
                round4(psiConf20),
                round4(psiBright10),
                round4(psiBright20),
                round4(psiConf10),
                round4(psiConf20),
                velocity,
                DRIFT_SIGMA_THRESHOLD,
                PSI_MODERATE_THRESHOLD,
                PSI_CRITICAL_THRESHOLD,
                etaMod,
                etaCrit,
                status,
                summary,
                Instant.now(),
                trend
        );
    }

    @Transactional(readOnly = true)
    public List<ModelDriftBaseline> listOrgBaselines() {
        Long orgId = TenantContext.requireOrgId();
        return baselineRepository.findByOrgIdOrderByUpdatedAtDesc(orgId);
    }

    public double computeMean(List<Double> values) {
        if (values == null || values.isEmpty()) {
            return 0.0;
        }
        return values.stream()
                .filter(DriftAnalysisService::isFinite)
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0.0);
    }

    public double computeStdDev(List<Double> values, double mean) {
        if (values == null || values.size() < 2) {
            return 0.0;
        }
        double variance = values.stream()
                .filter(DriftAnalysisService::isFinite)
                .mapToDouble(v -> Math.pow(v - mean, 2))
                .average()
                .orElse(0.0);
        return Math.sqrt(Math.max(0.0, variance));
    }

    public double computeZScore(
            double value,
            double mean,
            double stdDev,
            int sampleCount,
            double zeroStdDelta
    ) {
        if (!Double.isFinite(value) || sampleCount < MIN_BASELINE_SAMPLES) {
            return 0.0;
        }
        double diff = value - mean;
        if (stdDev > 1e-6) {
            return diff / stdDev;
        }
        if (Math.abs(diff) <= zeroStdDelta) {
            return 0.0;
        }
        return Math.signum(diff) * (Math.abs(diff) / Math.max(zeroStdDelta, 1e-6)) * DRIFT_SIGMA_THRESHOLD;
    }

    public boolean isOutlier(
            double value,
            double mean,
            double stdDev,
            int sampleCount,
            double zeroStdDelta
    ) {
        if (!Double.isFinite(value) || sampleCount < MIN_BASELINE_SAMPLES) {
            return false;
        }
        if (stdDev > 1e-6) {
            return Math.abs(value - mean) > DRIFT_SIGMA_THRESHOLD * stdDev;
        }
        return Math.abs(value - mean) > zeroStdDelta;
    }

    public double computePsiFromValues(List<Double> baselineValues, List<Double> actualValues, double[] cutoffs) {
        if (baselineValues == null || baselineValues.size() < MIN_BASELINE_SAMPLES
                || actualValues == null || actualValues.isEmpty()) {
            return 0.0;
        }
        double[] expectedDist = bucketDistribution(baselineValues, cutoffs);
        double[] actualDist = bucketDistribution(actualValues, cutoffs);
        return computePsi(expectedDist, actualDist);
    }

    public double computePsi(double[] expectedDist, double[] actualDist) {
        double psi = 0.0;
        for (int i = 0; i < expectedDist.length; i++) {
            double e = Math.max(expectedDist[i], EPSILON);
            double a = Math.max(actualDist[i], EPSILON);
            psi += (a - e) * Math.log(a / e);
        }
        return round4(Math.max(0.0, psi));
    }

    private double[] bucketDistribution(List<Double> values, double[] cutoffs) {
        double[] counts = new double[cutoffs.length + 1];
        int validCount = 0;
        for (Double val : values) {
            if (!isFinite(val)) {
                continue;
            }
            validCount++;
            boolean placed = false;
            for (int i = 0; i < cutoffs.length; i++) {
                if (val <= cutoffs[i]) {
                    counts[i] += 1.0;
                    placed = true;
                    break;
                }
            }
            if (!placed) {
                counts[counts.length - 1] += 1.0;
            }
        }
        if (validCount == 0) {
            double uniform = 1.0 / counts.length;
            double[] fallback = new double[counts.length];
            for (int i = 0; i < fallback.length; i++) {
                fallback[i] = uniform;
            }
            return fallback;
        }
        for (int i = 0; i < counts.length; i++) {
            counts[i] /= validCount;
        }
        return counts;
    }

    private Double estimateHoursToBreach(double currentPsi, double velocityPerHour, double threshold) {
        if (currentPsi >= threshold) {
            return 0.0;
        }
        if (velocityPerHour <= 0.0005) {
            return null;
        }
        return round2((threshold - currentPsi) / velocityPerHour);
    }

    private String resolvePsiStatus(int baselineCount, double psi10) {
        if (baselineCount < MIN_BASELINE_SAMPLES) {
            return "INSUFFICIENT_DATA";
        }
        if (psi10 >= PSI_CRITICAL_THRESHOLD) {
            return "CRITICAL_BREACH";
        }
        if (psi10 >= PSI_MODERATE_THRESHOLD) {
            return "MODERATE_DRIFT";
        }
        return "STABLE";
    }

    private ModelVersion resolveModel(Long orgId, Long requestedModelVersionId, String requestedVersionTag) {
        if (requestedModelVersionId != null) {
            return modelVersionRepository.findByIdAndOrgId(requestedModelVersionId, orgId)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND,
                            "Model version not found: " + requestedModelVersionId
                    ));
        }
        List<ModelVersion> orgModels = modelVersionRepository.findByOrgIdOrderByCreatedAtDesc(orgId);
        if (orgModels.isEmpty()) {
            return null;
        }
        if (requestedVersionTag != null && !requestedVersionTag.isBlank()) {
            String targetTag = requestedVersionTag.trim().toLowerCase(Locale.ROOT);
            return orgModels.stream()
                    .filter(m -> targetTag.equals(m.getVersionTag().toLowerCase(Locale.ROOT)))
                    .findFirst()
                    .orElse(orgModels.getFirst());
        }
        return orgModels.getFirst();
    }

    private void saveOrUpdateBaseline(
            Long orgId,
            Long modelVersionId,
            int sampleCount,
            double confMean,
            double confStd,
            double brightMean,
            double brightStd,
            double psiConf10,
            double psiConf20,
            double psiBright10,
            double psiBright20,
            double velocity,
            String status
    ) {
        ModelDriftBaseline baseline = baselineRepository.findByOrgIdAndModelVersionId(orgId, modelVersionId)
                .orElseGet(() -> ModelDriftBaseline.builder()
                        .orgId(orgId)
                        .modelVersionId(modelVersionId)
                        .build());

        baseline.setBaselineSampleCount(sampleCount);
        baseline.setConfidenceMean(round4(confMean));
        baseline.setConfidenceStdDev(round4(confStd));
        baseline.setBrightnessMean(round4(brightMean));
        baseline.setBrightnessStdDev(round4(brightStd));
        baseline.setPsiConfidence10(round4(psiConf10));
        baseline.setPsiConfidence20(round4(psiConf20));
        baseline.setPsiBrightness10(round4(psiBright10));
        baseline.setPsiBrightness20(round4(psiBright20));
        baseline.setDriftVelocityPerHour(round4(velocity));
        baseline.setStatus(status);
        baseline.setUpdatedAt(Instant.now());
        baselineRepository.save(baseline);
    }

    private String buildEvaluationReason(
            int sampleCount,
            boolean confDrift,
            boolean brightDrift,
            double conf,
            double confMean,
            double confStd,
            double zConf,
            double bright,
            double brightMean,
            double brightStd,
            double zBright,
            double psiConf10
    ) {
        if (sampleCount < MIN_BASELINE_SAMPLES) {
            return "Establishing baseline (" + sampleCount + "/" + MIN_BASELINE_SAMPLES + " trusted samples collected).";
        }
        if (!confDrift && !brightDrift) {
            return String.format(
                    Locale.ROOT,
                    "Within baseline thresholds (|z_conf|=%.2f, |z_bright|=%.2f <= %.1fσ; PSI_10=%.4f).",
                    Math.abs(zConf), Math.abs(zBright), DRIFT_SIGMA_THRESHOLD, psiConf10
            );
        }
        List<String> parts = new ArrayList<>();
        if (confDrift) {
            parts.add(String.format(
                    Locale.ROOT,
                    "Confidence %.3f deviated from baseline mean %.3f (std=%.4f, z=%.2f, threshold=±%.1fσ)",
                    conf, confMean, confStd, zConf, DRIFT_SIGMA_THRESHOLD
            ));
        }
        if (brightDrift) {
            parts.add(String.format(
                    Locale.ROOT,
                    "Brightness %.1f deviated from baseline mean %.1f (std=%.2f, z=%.2f, threshold=±%.1fσ)",
                    bright, brightMean, brightStd, zBright, DRIFT_SIGMA_THRESHOLD
            ));
        }
        parts.add(String.format(Locale.ROOT, "Window PSI_10=%.4f.", psiConf10));
        return String.join(" | ", parts);
    }

    private String buildAnalysisSummary(
            ModelVersion model,
            int baselineSamples,
            int totalLogs,
            double confMean,
            double confStd,
            double brightMean,
            double brightStd,
            double psi10,
            double psi20,
            String status
    ) {
        if (baselineSamples < MIN_BASELINE_SAMPLES) {
            return "Insufficient trusted samples (" + baselineSamples + "/" + MIN_BASELINE_SAMPLES
                    + ") for " + model.getModelName() + " (" + model.getVersionTag() + ").";
        }
        return String.format(
                Locale.ROOT,
                "%s (%s) [%s]: %d baseline / %d total logs · Confidence μ=%.3f σ=%.4f · Brightness μ=%.1f σ=%.2f · PSI_10=%.4f, PSI_20=%.4f",
                model.getModelName(), model.getVersionTag(), status, baselineSamples, totalLogs,
                confMean, confStd, brightMean, brightStd, psi10, psi20
        );
    }

    private static List<Double> extractFinite(List<Double> raw) {
        return raw.stream().filter(DriftAnalysisService::isFinite).toList();
    }

    private static boolean isFinite(Double v) {
        return v != null && Double.isFinite(v);
    }

    private static double round4(double v) {
        return Double.isFinite(v) ? Math.round(v * 10000.0) / 10000.0 : 0.0;
    }

    private static double round2(double v) {
        return Double.isFinite(v) ? Math.round(v * 100.0) / 100.0 : 0.0;
    }

    public record DriftEvaluation(
            boolean driftDetected,
            double confidenceMean,
            double confidenceStdDev,
            double brightnessMean,
            double brightnessStdDev,
            double zScoreConfidence,
            double zScoreBrightness,
            double psiConfidence10,
            double psiConfidence20,
            double psiBrightness10,
            double psiBrightness20,
            String reason
    ) {
    }
}
