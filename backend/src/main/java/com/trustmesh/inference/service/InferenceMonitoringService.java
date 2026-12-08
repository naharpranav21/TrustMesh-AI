package com.trustmesh.inference.service;

import com.trustmesh.auth.security.TenantContext;
import com.trustmesh.crypto.CryptoUtils;
import com.trustmesh.dataset.entity.DatasetVersion;
import com.trustmesh.dataset.repository.DatasetVersionRepository;
import com.trustmesh.inference.dto.InferenceLogResponse;
import com.trustmesh.inference.dto.LogInferenceRequest;
import com.trustmesh.inference.entity.InferenceLog;
import com.trustmesh.inference.entity.VerificationStatus;
import com.trustmesh.inference.repository.InferenceLogRepository;
import com.trustmesh.model.entity.ModelVersion;
import com.trustmesh.model.repository.ModelVersionRepository;
import com.trustmesh.provenance.entity.SecurityIncident;
import com.trustmesh.provenance.repository.SecurityIncidentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class InferenceMonitoringService {

    private static final double DRIFT_SIGMA_THRESHOLD = 2.5;
    private static final int MIN_BASELINE_SAMPLES = 3;
    private static final double CONFIDENCE_ZERO_STD_DELTA = 0.15;
    private static final double BRIGHTNESS_ZERO_STD_DELTA = 25.0;

    private final InferenceLogRepository inferenceLogRepository;
    private final ModelVersionRepository modelVersionRepository;
    private final DatasetVersionRepository datasetVersionRepository;
    private final SecurityIncidentRepository securityIncidentRepository;

    @Transactional(readOnly = true)
    public List<InferenceLogResponse> listInferences(String statusFilter) {
        Long orgId = TenantContext.requireOrgId();
        List<InferenceLog> logs;
        if (statusFilter == null || statusFilter.isBlank() || "ALL".equalsIgnoreCase(statusFilter.trim())) {
            logs = inferenceLogRepository.findByOrgIdOrderByTimestampDesc(orgId);
        } else {
            VerificationStatus parsedStatus = parseStatus(statusFilter);
            logs = inferenceLogRepository.findByOrgIdAndVerificationStatusOrderByTimestampDesc(orgId, parsedStatus);
        }
        return logs.stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public InferenceLogResponse getInference(Long inferenceId) {
        Long orgId = TenantContext.requireOrgId();
        InferenceLog log = inferenceLogRepository.findByIdAndOrgId(inferenceId, orgId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Inference log not found: " + inferenceId
                ));
        return toResponse(log);
    }

    @Transactional
    public InferenceLogResponse logInference(LogInferenceRequest request) {
        TenantContext.requireWriteAccess();
        Long orgId = TenantContext.requireOrgId();
        Long userId = TenantContext.requireUserId();
        ModelVersion modelVersion = resolveModelVersion(orgId, request);

        String outputPrediction = firstNonBlank(request.outputPrediction(), request.prediction(), "UNKNOWN");
        double confidenceScore = resolveBoundedDouble(
                request.confidenceScore(),
                request.confidence(),
                0.90,
                0.0,
                1.0
        );
        double inputBrightnessMean = resolveBoundedDouble(
                request.inputBrightnessMean(),
                null,
                128.0,
                0.0,
                255.0
        );
        String executionEnv = firstNonBlank(request.executionEnv(), request.environment(), "prod-us-east-1a");
        String modelFingerprintUsed = firstNonBlank(
                request.modelFingerprintUsed(),
                request.runtimeModelSha256(),
                modelVersion.getSha256Fingerprint()
        ).toLowerCase(Locale.ROOT);

        String inputImageHash = firstNonBlank(request.inputImageHash(), request.inputSha256(), null);
        if (inputImageHash == null) {
            inputImageHash = CryptoUtils.sha256(
                    (outputPrediction + ":" + Instant.now()).getBytes(StandardCharsets.UTF_8)
            );
        }

        boolean fingerprintMatches = modelVersion.getSha256Fingerprint().equalsIgnoreCase(modelFingerprintUsed);
        if (!fingerprintMatches) {
            InferenceLog saved = inferenceLogRepository.save(InferenceLog.builder()
                    .orgId(orgId)
                    .createdByUserId(userId)
                    .inputImageHash(inputImageHash)
                    .inputBrightnessMean(inputBrightnessMean)
                    .outputPrediction(outputPrediction)
                    .confidenceScore(confidenceScore)
                    .modelVersionId(modelVersion.getId())
                    .modelFingerprintUsed(modelFingerprintUsed)
                    .executionEnv(executionEnv)
                    .verificationStatus(VerificationStatus.MODEL_MISMATCH)
                    .timestamp(Instant.now())
                    .build());

            securityIncidentRepository.save(SecurityIncident.builder()
                    .orgId(orgId)
                    .createdByUserId(userId)
                    .incidentType("TAMPER")
                    .severity("CRITICAL")
                    .targetEntityType("MODEL_VERSION")
                    .targetEntityId(modelVersion.getId())
                    .actor(executionEnv)
                    .title("Model fingerprint mismatch during inference on "
                            + modelVersion.getModelName() + " (" + modelVersion.getVersionTag() + ")")
                    .description("Expected SHA-256 " + modelVersion.getSha256Fingerprint()
                            + ", runtime observed " + modelFingerprintUsed)
                    .resolved(false)
                    .timestamp(Instant.now())
                    .build());

            return toResponse(saved);
        }

        List<InferenceLog> baseline = inferenceLogRepository
                .findTop30ByOrgIdAndModelVersionIdAndVerificationStatusOrderByTimestampDesc(
                        orgId,
                        modelVersion.getId(),
                        VerificationStatus.TRUSTED
                );

        boolean confidenceDrift = isStatisticalOutlier(
                confidenceScore,
                baseline.stream().map(InferenceLog::getConfidenceScore).toList(),
                CONFIDENCE_ZERO_STD_DELTA
        );
        boolean brightnessDrift = isStatisticalOutlier(
                inputBrightnessMean,
                baseline.stream().map(InferenceLog::getInputBrightnessMean).toList(),
                BRIGHTNESS_ZERO_STD_DELTA
        );

        boolean driftDetected = confidenceDrift || brightnessDrift;
        VerificationStatus finalStatus = driftDetected
                ? VerificationStatus.DRIFT_DETECTED
                : VerificationStatus.TRUSTED;

        InferenceLog saved = inferenceLogRepository.save(InferenceLog.builder()
                .orgId(orgId)
                .createdByUserId(userId)
                .inputImageHash(inputImageHash)
                .inputBrightnessMean(inputBrightnessMean)
                .outputPrediction(outputPrediction)
                .confidenceScore(confidenceScore)
                .modelVersionId(modelVersion.getId())
                .modelFingerprintUsed(modelFingerprintUsed)
                .executionEnv(executionEnv)
                .verificationStatus(finalStatus)
                .timestamp(Instant.now())
                .build());

        if (driftDetected) {
            String reason = confidenceDrift && brightnessDrift
                    ? "confidenceScore and inputBrightnessMean"
                    : confidenceDrift ? "confidenceScore" : "inputBrightnessMean";

            securityIncidentRepository.save(SecurityIncident.builder()
                    .orgId(orgId)
                    .createdByUserId(userId)
                    .incidentType("DRIFT")
                    .severity("MEDIUM")
                    .targetEntityType("INFERENCE_LOG")
                    .targetEntityId(saved.getId())
                    .actor(executionEnv)
                    .title("Statistical shift detected on "
                            + modelVersion.getModelName() + " (" + modelVersion.getVersionTag() + ")")
                    .description("Statistical shift detected — requires review, not auto-classified as attack. "
                            + reason + " deviated >" + DRIFT_SIGMA_THRESHOLD + "σ from rolling baseline.")
                    .resolved(false)
                    .timestamp(Instant.now())
                    .build());
        }

        return toResponse(saved);
    }

    private boolean isStatisticalOutlier(double value, List<Double> baseline, double zeroStdDelta) {
        if (baseline.size() < MIN_BASELINE_SAMPLES) {
            return false;
        }
        double mean = baseline.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double variance = baseline.stream()
                .mapToDouble(v -> Math.pow(v - mean, 2))
                .average()
                .orElse(0.0);
        double stdDev = Math.sqrt(variance);

        if (stdDev > 1e-6) {
            return Math.abs(value - mean) > DRIFT_SIGMA_THRESHOLD * stdDev;
        }
        return Math.abs(value - mean) > zeroStdDelta;
    }

    private ModelVersion resolveModelVersion(Long orgId, LogInferenceRequest request) {
        if (request.modelVersionId() != null) {
            return modelVersionRepository.findByIdAndOrgId(request.modelVersionId(), orgId)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND,
                            "Model version not found: " + request.modelVersionId()
                    ));
        }

        String modelName = firstNonBlank(request.modelName(), null, null);
        String versionTag = firstNonBlank(request.modelVersion(), request.versionTag(), null);
        if (modelName != null && versionTag != null) {
            return modelVersionRepository
                    .findByOrgIdAndModelNameIgnoreCaseAndVersionTagIgnoreCase(orgId, modelName, versionTag)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND,
                            "Model version not found: " + modelName + " " + versionTag
                    ));
        }

        throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Provide modelVersionId or both modelName and modelVersion"
        );
    }

    private VerificationStatus parseStatus(String rawStatus) {
        try {
            return VerificationStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid verification status: " + rawStatus);
        }
    }

    private InferenceLogResponse toResponse(InferenceLog log) {
        ModelVersion model = modelVersionRepository.findById(log.getModelVersionId()).orElse(null);
        DatasetVersion datasetVersion = (model != null && model.getTrainingDatasetVersionId() != null)
                ? datasetVersionRepository.findById(model.getTrainingDatasetVersionId()).orElse(null)
                : null;

        String statusStr = log.getVerificationStatus().name();
        return new InferenceLogResponse(
                log.getId(),
                log.getTimestamp(),
                log.getModelVersionId(),
                model != null ? model.getModelName() : "unknown-model",
                model != null ? model.getVersionTag() : "unknown",
                log.getInputImageHash(),
                log.getInputImageHash(),
                log.getInputBrightnessMean(),
                log.getOutputPrediction(),
                log.getOutputPrediction(),
                log.getConfidenceScore(),
                log.getConfidenceScore(),
                log.getExecutionEnv(),
                log.getExecutionEnv(),
                statusStr,
                statusStr,
                model != null ? model.getSha256Fingerprint() : "",
                log.getModelFingerprintUsed(),
                datasetVersion != null ? datasetVersion.getDataset().getName() : null,
                datasetVersion != null ? datasetVersion.getVersionTag() : null,
                datasetVersion != null ? datasetVersion.getContributor() : null,
                model != null ? model.getContributor() : null
        );
    }

    private String firstNonBlank(String primary, String secondary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary.trim();
        }
        if (secondary != null && !secondary.isBlank()) {
            return secondary.trim();
        }
        return fallback;
    }

    private double resolveBoundedDouble(Double primary, Double secondary, double fallback, double min, double max) {
        Double chosen = primary != null ? primary : secondary;
        double value = chosen != null ? chosen : fallback;
        return Math.max(min, Math.min(max, value));
    }
}
