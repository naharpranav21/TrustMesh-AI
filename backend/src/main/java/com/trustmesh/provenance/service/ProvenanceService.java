package com.trustmesh.provenance.service;

import com.trustmesh.auth.security.TenantContext;
import com.trustmesh.dataset.entity.Dataset;
import com.trustmesh.dataset.entity.DatasetVersion;
import com.trustmesh.dataset.repository.DatasetRepository;
import com.trustmesh.dataset.repository.DatasetVersionRepository;
import com.trustmesh.inference.entity.InferenceLog;
import com.trustmesh.inference.entity.VerificationStatus;
import com.trustmesh.inference.repository.InferenceLogRepository;
import com.trustmesh.model.entity.ApprovalStatus;
import com.trustmesh.model.entity.ModelVersion;
import com.trustmesh.model.repository.ModelVersionRepository;
import com.trustmesh.provenance.dto.DashboardSummaryResponse;
import com.trustmesh.provenance.dto.DashboardSummaryResponse.PipelineHealthMetrics;
import com.trustmesh.provenance.dto.DashboardSummaryResponse.SecurityIncidentResponse;
import com.trustmesh.provenance.dto.ProvenanceTraceResponse;
import com.trustmesh.provenance.dto.ProvenanceTraceResponse.AttributionTrace;
import com.trustmesh.provenance.dto.ProvenanceTraceResponse.InferenceEventTrace;
import com.trustmesh.provenance.dto.ProvenanceTraceResponse.ModelArtifactTrace;
import com.trustmesh.provenance.dto.ProvenanceTraceResponse.TrainingDatasetTrace;
import com.trustmesh.provenance.entity.SecurityIncident;
import com.trustmesh.provenance.repository.SecurityIncidentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ProvenanceService {

    private final InferenceLogRepository inferenceLogRepository;
    private final ModelVersionRepository modelVersionRepository;
    private final DatasetVersionRepository datasetVersionRepository;
    private final DatasetRepository datasetRepository;
    private final SecurityIncidentRepository securityIncidentRepository;

    @Transactional(readOnly = true)
    public ProvenanceTraceResponse traceInference(Long inferenceId) {
        Long orgId = TenantContext.requireOrgId();
        InferenceLog log = inferenceLogRepository.findByIdAndOrgId(inferenceId, orgId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Inference log not found: " + inferenceId
                ));

        ModelVersion model = modelVersionRepository.findByIdAndOrgId(log.getModelVersionId(), orgId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Linked model version not found: " + log.getModelVersionId()
                ));

        DatasetVersion datasetVersion = model.getTrainingDatasetVersionId() != null
                ? datasetVersionRepository.findById(model.getTrainingDatasetVersionId()).orElse(null)
                : null;
        Dataset dataset = datasetVersion != null ? datasetVersion.getDataset() : null;

        String driftNote = log.getVerificationStatus() == VerificationStatus.DRIFT_DETECTED
                ? "Statistical shift detected — requires review, not auto-classified as attack"
                : null;

        boolean hashMatch = model.getSha256Fingerprint().equalsIgnoreCase(log.getModelFingerprintUsed());

        String fallbackDatasetName = (model.getTrainingDatasetLabel() != null && !model.getTrainingDatasetLabel().isBlank())
                ? model.getTrainingDatasetLabel()
                : "unlinked";

        return new ProvenanceTraceResponse(
                log.getId(),
                new InferenceEventTrace(
                        log.getOutputPrediction(),
                        log.getConfidenceScore(),
                        log.getExecutionEnv(),
                        log.getVerificationStatus().name(),
                        log.getTimestamp(),
                        driftNote
                ),
                new ModelArtifactTrace(
                        model.getModelName(),
                        model.getVersionTag(),
                        model.getSha256Fingerprint(),
                        log.getModelFingerprintUsed(),
                        hashMatch,
                        model.getApprovalStatus().name()
                ),
                new TrainingDatasetTrace(
                        dataset != null ? dataset.getName() : fallbackDatasetName,
                        datasetVersion != null ? datasetVersion.getVersionTag() : "unlinked",
                        datasetVersion != null ? datasetVersion.getMerkleRoot() : ""
                ),
                new AttributionTrace(
                        datasetVersion != null ? datasetVersion.getContributor() : "unknown",
                        model.getContributor()
                )
        );
    }

    @Transactional(readOnly = true)
    public DashboardSummaryResponse getDashboardSummary() {
        Long orgId = TenantContext.requireOrgId();
        List<Dataset> datasets = datasetRepository.findByOrgIdOrderByUpdatedAtDesc(orgId);
        long totalDatasets = datasets.size();
        long verifiedDatasets = datasets.stream()
                .filter(ds -> "VERIFIED".equalsIgnoreCase(ds.getStatus()))
                .count();

        List<ModelVersion> models = modelVersionRepository.findByOrgIdOrderByCreatedAtDesc(orgId);
        long totalModels = models.size();
        long approvedModels = models.stream()
                .filter(m -> m.getApprovalStatus() == ApprovalStatus.APPROVED)
                .count();
        long flaggedModels = models.stream()
                .filter(m -> m.getApprovalStatus() == ApprovalStatus.FLAGGED)
                .count();
        long signedModels = models.stream()
                .filter(ModelVersion::isSignatureVerified)
                .count();

        long totalInferences = inferenceLogRepository.countByOrgId(orgId);
        long trustedInferences = inferenceLogRepository.countByOrgIdAndVerificationStatus(orgId, VerificationStatus.TRUSTED);

        long tamperAlerts = securityIncidentRepository.countByOrgIdAndIncidentTypeAndResolvedFalse(orgId, "TAMPER");
        long driftAlerts = securityIncidentRepository.countByOrgIdAndIncidentTypeAndResolvedFalse(orgId, "DRIFT");

        double merkleRate = percentage(verifiedDatasets, totalDatasets, 100.0);
        double signatureCoverage = percentage(signedModels, totalModels, 100.0);
        double baselineStability = percentage(trustedInferences, totalInferences, 100.0);

        List<SecurityIncidentResponse> incidents = securityIncidentRepository.findTop20ByOrgIdOrderByTimestampDesc(orgId)
                .stream()
                .map(this::toIncidentResponse)
                .toList();

        return new DashboardSummaryResponse(
                verifiedDatasets,
                totalDatasets,
                approvedModels,
                flaggedModels,
                totalInferences,
                totalInferences,
                tamperAlerts,
                tamperAlerts,
                driftAlerts,
                driftAlerts,
                new PipelineHealthMetrics(merkleRate, signatureCoverage, baselineStability),
                incidents
        );
    }

    @Transactional(readOnly = true)
    public List<SecurityIncidentResponse> listIncidents() {
        Long orgId = TenantContext.requireOrgId();
        return securityIncidentRepository.findByOrgIdOrderByTimestampDesc(orgId).stream()
                .map(this::toIncidentResponse)
                .toList();
    }

    private SecurityIncidentResponse toIncidentResponse(SecurityIncident incident) {
        return new SecurityIncidentResponse(
                incident.getId(),
                incident.getIncidentType(),
                incident.getIncidentType(),
                incident.getSeverity(),
                incident.getTargetEntityType(),
                incident.getTargetEntityId(),
                incident.getActor(),
                formatSourceLabel(incident.getTargetEntityType()),
                incident.getTitle(),
                incident.getDescription(),
                incident.getDescription(),
                incident.isResolved(),
                incident.getTimestamp()
        );
    }

    private String formatSourceLabel(String targetEntityType) {
        if (targetEntityType == null) {
            return "TrustMesh Monitor";
        }
        return switch (targetEntityType.toUpperCase()) {
            case "MODEL_VERSION" -> "Model Registry";
            case "DATASET_VERSION" -> "Dataset Integrity";
            case "INFERENCE_LOG" -> "Inference Monitor";
            default -> targetEntityType;
        };
    }

    private double percentage(long numerator, long denominator, double defaultWhenEmpty) {
        if (denominator <= 0) {
            return defaultWhenEmpty;
        }
        return Math.round(((double) numerator / denominator) * 1000.0) / 10.0;
    }
}
