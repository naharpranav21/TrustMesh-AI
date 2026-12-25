package com.trustmesh.provenance.service;

import com.trustmesh.auth.security.TenantContext;
import com.trustmesh.dataset.entity.Dataset;
import com.trustmesh.dataset.entity.DatasetVerificationRecord;
import com.trustmesh.dataset.entity.DatasetVersion;
import com.trustmesh.dataset.repository.DatasetRepository;
import com.trustmesh.dataset.repository.DatasetVerificationRecordRepository;
import com.trustmesh.dataset.repository.DatasetVersionRepository;
import com.trustmesh.inference.entity.InferenceLog;
import com.trustmesh.inference.entity.VerificationStatus;
import com.trustmesh.inference.repository.InferenceLogRepository;
import com.trustmesh.model.entity.ApprovalStatus;
import com.trustmesh.model.entity.ModelVerificationRecord;
import com.trustmesh.model.entity.ModelVersion;
import com.trustmesh.model.repository.ModelVerificationRecordRepository;
import com.trustmesh.model.repository.ModelVersionRepository;
import com.trustmesh.monitor.entity.ModelMonitorConfig;
import com.trustmesh.monitor.entity.ModelMonitorEvent;
import com.trustmesh.monitor.entity.MonitorStatus;
import com.trustmesh.monitor.repository.ModelMonitorConfigRepository;
import com.trustmesh.monitor.repository.ModelMonitorEventRepository;
import com.trustmesh.provenance.dto.DashboardSummaryResponse;
import com.trustmesh.provenance.dto.DashboardSummaryResponse.ActivityTimelineItem;
import com.trustmesh.provenance.dto.DashboardSummaryResponse.ModelIntegrityTrendPoint;
import com.trustmesh.provenance.dto.DashboardSummaryResponse.MonitorSummaryItem;
import com.trustmesh.provenance.dto.DashboardSummaryResponse.PipelineHealthMetrics;
import com.trustmesh.provenance.dto.DashboardSummaryResponse.SecurityIncidentResponse;
import com.trustmesh.provenance.dto.DashboardSummaryResponse.VerificationHistoryPoint;
import com.trustmesh.provenance.dto.ProvenanceTraceResponse;
import com.trustmesh.provenance.dto.ProvenanceTraceResponse.AttributionTrace;
import com.trustmesh.provenance.dto.ProvenanceTraceResponse.InferenceEventTrace;
import com.trustmesh.provenance.dto.ProvenanceTraceResponse.ModelArtifactTrace;
import com.trustmesh.provenance.dto.ProvenanceTraceResponse.TrainingDatasetTrace;
import com.trustmesh.provenance.entity.IncidentStatus;
import com.trustmesh.provenance.entity.SecurityIncident;
import com.trustmesh.provenance.repository.SecurityIncidentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ProvenanceService {

    private static final DateTimeFormatter SHORT_DAY_FMT = DateTimeFormatter.ofPattern("MMM dd").withZone(ZoneOffset.UTC);

    private final InferenceLogRepository inferenceLogRepository;
    private final ModelVersionRepository modelVersionRepository;
    private final DatasetVersionRepository datasetVersionRepository;
    private final DatasetRepository datasetRepository;
    private final DatasetVerificationRecordRepository datasetVerificationRecordRepository;
    private final ModelVerificationRecordRepository modelVerificationRecordRepository;
    private final ModelMonitorConfigRepository monitorConfigRepository;
    private final ModelMonitorEventRepository monitorEventRepository;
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

        long activeMonitors = monitorConfigRepository.countByOrgIdAndStatus(orgId, MonitorStatus.RUNNING);
        long totalVerificationChecks = datasetVerificationRecordRepository.countByOrgId(orgId)
                + modelVerificationRecordRepository.countByOrgId(orgId);
        long openIncidents = securityIncidentRepository.countByOrgIdAndStatusNot(orgId, IncidentStatus.RESOLVED);

        List<SecurityIncident> unresolvedList = securityIncidentRepository.findByOrgIdAndStatusNot(orgId, IncidentStatus.RESOLVED);
        long driftAlerts = unresolvedList.stream()
                .filter(inc -> "DRIFT".equalsIgnoreCase(inc.getIncidentType()))
                .count();
        long tamperAlerts = unresolvedList.stream()
                .filter(inc -> !"DRIFT".equalsIgnoreCase(inc.getIncidentType())
                        && !"REMEDIATION".equalsIgnoreCase(inc.getIncidentType()))
                .count();

        double merkleRate = percentage(verifiedDatasets, totalDatasets, 100.0);
        double signatureCoverage = percentage(signedModels, totalModels, 100.0);
        double baselineStability = percentage(trustedInferences, totalInferences, 100.0);

        List<SecurityIncident> recentRawIncidents = securityIncidentRepository.findTop20ByOrgIdOrderByTimestampDesc(orgId);
        List<SecurityIncidentResponse> incidents = recentRawIncidents.stream()
                .map(this::toIncidentResponse)
                .toList();

        List<ModelVerificationRecord> allModelChecks = modelVerificationRecordRepository.findByOrgIdOrderByVerificationTimestampDesc(orgId);
        List<DatasetVerificationRecord> allDatasetChecks = datasets.stream()
                .flatMap(d -> datasetVerificationRecordRepository.findByOrgIdAndDatasetIdOrderByVerifiedAtDesc(orgId, d.getId()).stream())
                .toList();

        List<VerificationHistoryPoint> verificationHistory = buildVerificationHistory(allDatasetChecks, allModelChecks);
        List<ModelIntegrityTrendPoint> modelIntegrityTrends = buildModelTrends(models, allModelChecks);

        List<ModelMonitorConfig> orgMonitors = monitorConfigRepository.findByOrgIdOrderByUpdatedAtDesc(orgId);
        List<MonitorSummaryItem> monitorSummaries = orgMonitors.stream()
                .map(m -> new MonitorSummaryItem(
                        m.getId(),
                        m.getModelName(),
                        m.getVersionTag(),
                        m.getDirectoryPath(),
                        m.getTargetFileName(),
                        m.getStatus().name(),
                        m.getLastCheckedAt(),
                        m.getEventsCount(),
                        m.getMismatchCount()
                ))
                .toList();

        List<ModelMonitorEvent> monitorEvents = monitorEventRepository.findTop50ByOrgIdOrderByDetectedAtDesc(orgId);
        List<ActivityTimelineItem> activityTimeline = buildActivityTimeline(
                recentRawIncidents,
                allDatasetChecks,
                allModelChecks,
                monitorEvents
        );

        return new DashboardSummaryResponse(
                verifiedDatasets,
                totalDatasets,
                totalModels,
                approvedModels,
                flaggedModels,
                activeMonitors,
                totalVerificationChecks,
                openIncidents,
                totalInferences,
                totalInferences,
                tamperAlerts,
                tamperAlerts,
                driftAlerts,
                driftAlerts,
                new PipelineHealthMetrics(merkleRate, signatureCoverage, baselineStability),
                incidents,
                verificationHistory,
                modelIntegrityTrends,
                activityTimeline,
                monitorSummaries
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
        String statusStr = incident.getStatus() != null
                ? incident.getStatus().name()
                : (incident.isResolved() ? IncidentStatus.RESOLVED.name() : IncidentStatus.OPEN.name());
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
                statusStr,
                incident.getTimestamp()
        );
    }

    private List<VerificationHistoryPoint> buildVerificationHistory(
            List<DatasetVerificationRecord> datasetChecks,
            List<ModelVerificationRecord> modelChecks
    ) {
        Map<String, long[]> buckets = new LinkedHashMap<>();
        Map<String, Instant> bucketTimes = new LinkedHashMap<>();

        List<VerificationSample> samples = new ArrayList<>();
        for (DatasetVerificationRecord rec : datasetChecks) {
            samples.add(new VerificationSample(rec.getVerifiedAt(), rec.isMerkleMatch()));
        }
        for (ModelVerificationRecord rec : modelChecks) {
            samples.add(new VerificationSample(rec.getVerificationTimestamp(), "MATCH".equalsIgnoreCase(rec.getVerificationResult())));
        }
        samples.sort(Comparator.comparing(VerificationSample::ts));

        for (VerificationSample sample : samples) {
            String key = SHORT_DAY_FMT.format(sample.ts());
            long[] counts = buckets.computeIfAbsent(key, ignored -> new long[2]);
            if (sample.matched()) {
                counts[0]++;
            } else {
                counts[1]++;
            }
            bucketTimes.put(key, sample.ts());
        }

        List<VerificationHistoryPoint> points = new ArrayList<>();
        for (Map.Entry<String, long[]> entry : buckets.entrySet()) {
            points.add(new VerificationHistoryPoint(
                    entry.getKey(),
                    entry.getValue()[0],
                    entry.getValue()[1],
                    bucketTimes.get(entry.getKey())
            ));
        }
        return points.size() > 10 ? points.subList(points.size() - 10, points.size()) : points;
    }

    private List<ModelIntegrityTrendPoint> buildModelTrends(
            List<ModelVersion> models,
            List<ModelVerificationRecord> modelChecks
    ) {
        List<ModelIntegrityTrendPoint> trends = new ArrayList<>();
        for (ModelVersion model : models) {
            List<ModelVerificationRecord> scoped = modelChecks.stream()
                    .filter(c -> model.getId().equals(c.getModelVersionId()))
                    .toList();
            long matches = scoped.stream().filter(c -> "MATCH".equalsIgnoreCase(c.getVerificationResult())).count();
            long mismatches = scoped.stream().filter(c -> !"MATCH".equalsIgnoreCase(c.getVerificationResult())).count();
            Instant lastVerified = scoped.isEmpty() ? model.getCreatedAt() : scoped.getFirst().getVerificationTimestamp();
            trends.add(new ModelIntegrityTrendPoint(
                    model.getId(),
                    model.getModelName(),
                    model.getVersionTag(),
                    model.getApprovalStatus().name(),
                    matches,
                    mismatches,
                    lastVerified
            ));
        }
        return trends;
    }

    private List<ActivityTimelineItem> buildActivityTimeline(
            List<SecurityIncident> incidents,
            List<DatasetVerificationRecord> datasetChecks,
            List<ModelVerificationRecord> modelChecks,
            List<ModelMonitorEvent> monitorEvents
    ) {
        List<ActivityTimelineItem> timeline = new ArrayList<>();
        incidents.stream().limit(10).forEach(inc -> timeline.add(new ActivityTimelineItem(
                "INCIDENT",
                inc.getTitle(),
                inc.getDescription(),
                inc.getIncidentType(),
                inc.getTimestamp()
        )));
        datasetChecks.stream().limit(6).forEach(rec -> timeline.add(new ActivityTimelineItem(
                "DATASET_VERIFICATION",
                "Verified dataset " + rec.getDatasetName() + " (" + rec.getVersionTag() + ")",
                rec.getSummary() + " · " + rec.getProcessingTimeMs() + " ms",
                rec.isMerkleMatch() ? "VERIFIED" : "FLAGGED",
                rec.getVerifiedAt()
        )));
        modelChecks.stream().limit(6).forEach(rec -> timeline.add(new ActivityTimelineItem(
                "MODEL_VERIFICATION",
                "Model check #" + rec.getId() + ": " + rec.getModelName() + " (" + rec.getModelVersion() + ")",
                rec.getSource() + " · " + rec.getVerificationResult() + " by " + rec.getVerifiedBy(),
                "MATCH".equalsIgnoreCase(rec.getVerificationResult()) ? "VERIFIED" : "TAMPER",
                rec.getVerificationTimestamp()
        )));
        monitorEvents.stream().limit(6).forEach(ev -> timeline.add(new ActivityTimelineItem(
                "WATCH_SERVICE",
                "WatchService [" + ev.getEventType() + "]: " + ev.getFileName(),
                ev.getDetails(),
                ev.isMatched() ? "VERIFIED" : "TAMPER",
                ev.getDetectedAt()
        )));

        return timeline.stream()
                .filter(item -> item.timestamp() != null)
                .sorted(Comparator.comparing(ActivityTimelineItem::timestamp).reversed())
                .limit(15)
                .toList();
    }

    private record VerificationSample(Instant ts, boolean matched) {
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
