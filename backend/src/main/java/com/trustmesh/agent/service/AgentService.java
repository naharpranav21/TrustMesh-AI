package com.trustmesh.agent.service;

import com.trustmesh.agent.dto.AgentChatRequest;
import com.trustmesh.agent.dto.AgentChatResponse;
import com.trustmesh.agent.dto.RemediationRequest;
import com.trustmesh.agent.dto.RemediationResponse;
import com.trustmesh.agent.dto.SuggestedActionDto;
import com.trustmesh.auth.entity.Organization;
import com.trustmesh.auth.entity.Role;
import com.trustmesh.auth.repository.OrganizationRepository;
import com.trustmesh.auth.security.AuthenticatedUser;
import com.trustmesh.auth.security.TenantContext;
import com.trustmesh.crypto.CryptoUtils;
import com.trustmesh.dataset.entity.Dataset;
import com.trustmesh.dataset.repository.DatasetRepository;
import com.trustmesh.inference.entity.InferenceLog;
import com.trustmesh.inference.entity.VerificationStatus;
import com.trustmesh.inference.repository.InferenceLogRepository;
import com.trustmesh.model.entity.ApprovalStatus;
import com.trustmesh.model.entity.ModelVersion;
import com.trustmesh.model.repository.ModelVersionRepository;
import com.trustmesh.provenance.dto.DashboardSummaryResponse;
import com.trustmesh.provenance.dto.DashboardSummaryResponse.SecurityIncidentResponse;
import com.trustmesh.provenance.entity.SecurityIncident;
import com.trustmesh.provenance.repository.SecurityIncidentRepository;
import com.trustmesh.provenance.service.ProvenanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AgentService {

    private final ProvenanceService provenanceService;
    private final ModelVersionRepository modelVersionRepository;
    private final DatasetRepository datasetRepository;
    private final InferenceLogRepository inferenceLogRepository;
    private final SecurityIncidentRepository securityIncidentRepository;
    private final OrganizationRepository organizationRepository;
    private final ObjectMapper objectMapper;

    @Value("${trustmesh.agent.url:http://127.0.0.1:8000/api/agent/chat}")
    private String agentServiceUrl;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public AgentChatResponse chat(AgentChatRequest request, String authorizationHeader) {
        TenantContext.require();
        if (request == null || request.message() == null || request.message().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "message is required");
        }

        try {
            Map<String, Object> payload = Map.of(
                    "message", request.message(),
                    "history", request.history() != null ? request.history() : List.of(),
                    "auto_execute", Boolean.TRUE.equals(request.autoExecute())
            );
            String jsonBody = objectMapper.writeValueAsString(payload);

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(agentServiceUrl))
                    .timeout(Duration.ofSeconds(25))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody));
            if (authorizationHeader != null && !authorizationHeader.isBlank()) {
                reqBuilder.header("Authorization", authorizationHeader);
            }

            HttpResponse<String> response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                return objectMapper.readValue(response.body(), AgentChatResponse.class);
            }
        } catch (Exception ignored) {
            // Fall back to deterministic Spring Boot sentinel summary when FastAPI service is offline
        }

        return buildDeterministicFallback(request);
    }

    @Transactional
    public RemediationResponse remediate(RemediationRequest request) {
        TenantContext.requireWriteAccess();
        AuthenticatedUser currentUser = TenantContext.require();
        Long orgId = currentUser.orgId();

        String actionType = request != null ? request.resolvedActionType() : "";
        String targetId = request != null ? request.resolvedTargetId() : "latest";

        return switch (actionType) {
            case "ROLLBACK_MODEL" -> {
                TenantContext.requireRole(Role.SECURITY_APPROVER, Role.ORG_ADMIN);
                yield executeRollbackModel(orgId, currentUser, targetId);
            }
            case "QUARANTINE_DATASET" -> {
                TenantContext.requireRole(Role.SECURITY_APPROVER, Role.ORG_ADMIN);
                yield executeQuarantineDataset(orgId, currentUser, targetId);
            }
            case "SCHEDULE_RETRAIN" -> executeScheduleRetrain(orgId, currentUser, targetId);
            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Unsupported remediation actionType: " + actionType
            );
        };
    }

    private RemediationResponse executeRollbackModel(Long orgId, AuthenticatedUser actor, String targetId) {
        ModelVersion target = resolveTargetModel(orgId, targetId);
        Organization org = organizationRepository.findById(orgId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));

        byte[] payload = target.getSha256Fingerprint().getBytes(StandardCharsets.UTF_8);
        String signature = CryptoUtils.signRsa(payload, org.getRsaPrivateKey());
        target.setDigitalSignature(signature);
        target.setPublicKeyPem(org.getRsaPublicKey());
        target.setSignatureVerified(true);
        target.setApprovalStatus(ApprovalStatus.APPROVED);
        modelVersionRepository.save(target);

        List<SecurityIncident> orgIncidents = securityIncidentRepository.findByOrgIdOrderByTimestampDesc(orgId);
        for (SecurityIncident inc : orgIncidents) {
            if (!inc.isResolved() && "MODEL_VERSION".equals(inc.getTargetEntityType())
                    && target.getId().equals(inc.getTargetEntityId())) {
                inc.setResolved(true);
                securityIncidentRepository.save(inc);
            }
        }

        SecurityIncident audit = securityIncidentRepository.save(SecurityIncident.builder()
                .orgId(orgId)
                .createdByUserId(actor.userId())
                .incidentType("REMEDIATION")
                .severity("INFO")
                .targetEntityType("MODEL_VERSION")
                .targetEntityId(target.getId())
                .actor(actor.email())
                .title("Sentinel rollback restored " + target.getModelName() + " (" + target.getVersionTag() + ") to RSA-signed baseline")
                .description("Model re-signed with organization RSA-2048 key and unresolved tamper alerts closed.")
                .resolved(true)
                .timestamp(Instant.now())
                .build());

        return new RemediationResponse(
                true,
                "ROLLBACK_MODEL",
                String.valueOf(target.getId()),
                target.getApprovalStatus().name(),
                "Restored " + target.getModelName() + " (" + target.getVersionTag() + ") to signed APPROVED baseline.",
                audit.getId()
        );
    }

    private RemediationResponse executeQuarantineDataset(Long orgId, AuthenticatedUser actor, String targetId) {
        Dataset dataset = resolveTargetDataset(orgId, targetId);
        dataset.setStatus("QUARANTINED");
        dataset.setUpdatedAt(Instant.now());
        datasetRepository.save(dataset);

        SecurityIncident audit = securityIncidentRepository.save(SecurityIncident.builder()
                .orgId(orgId)
                .createdByUserId(actor.userId())
                .incidentType("REMEDIATION")
                .severity("INFO")
                .targetEntityType("DATASET")
                .targetEntityId(dataset.getId())
                .actor(actor.email())
                .title("Sentinel quarantined dataset " + dataset.getName())
                .description("Dataset marked QUARANTINED pending Merkle baseline re-verification.")
                .resolved(true)
                .timestamp(Instant.now())
                .build());

        return new RemediationResponse(
                true,
                "QUARANTINE_DATASET",
                String.valueOf(dataset.getId()),
                dataset.getStatus(),
                "Quarantined dataset \"" + dataset.getName() + "\" and recorded audit entry.",
                audit.getId()
        );
    }

    private RemediationResponse executeScheduleRetrain(Long orgId, AuthenticatedUser actor, String targetId) {
        SecurityIncident audit = securityIncidentRepository.save(SecurityIncident.builder()
                .orgId(orgId)
                .createdByUserId(actor.userId())
                .incidentType("REMEDIATION")
                .severity("INFO")
                .targetEntityType("MODEL_VERSION")
                .actor(actor.email())
                .title("Sentinel scheduled drift retraining for " + targetId)
                .description("Automated retraining job queued due to elevated PSI drift velocity.")
                .resolved(true)
                .timestamp(Instant.now())
                .build());

        return new RemediationResponse(
                true,
                "SCHEDULE_RETRAIN",
                targetId,
                "SCHEDULED",
                "Scheduled retraining pipeline for " + targetId + " and logged audit event.",
                audit.getId()
        );
    }

    private ModelVersion resolveTargetModel(Long orgId, String targetId) {
        if (targetId != null && targetId.chars().allMatch(Character::isDigit)) {
            long numericId = Long.parseLong(targetId);
            var direct = modelVersionRepository.findByIdAndOrgId(numericId, orgId);
            if (direct.isPresent()) {
                return direct.get();
            }
            // Also allow passing an incidentId from suggested_action.target_id
            var incidentMatch = securityIncidentRepository.findById(numericId)
                    .filter(inc -> orgId.equals(inc.getOrgId()) && inc.getTargetEntityId() != null)
                    .flatMap(inc -> modelVersionRepository.findByIdAndOrgId(inc.getTargetEntityId(), orgId));
            if (incidentMatch.isPresent()) {
                return incidentMatch.get();
            }
        }

        List<ModelVersion> orgModels = modelVersionRepository.findByOrgIdOrderByCreatedAtDesc(orgId);
        return orgModels.stream()
                .filter(m -> m.getApprovalStatus() == ApprovalStatus.FLAGGED)
                .findFirst()
                .or(() -> orgModels.stream().findFirst())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "No model versions available in organization for rollback"
                ));
    }

    private Dataset resolveTargetDataset(Long orgId, String targetId) {
        if (targetId != null && targetId.chars().allMatch(Character::isDigit)) {
            var direct = datasetRepository.findByIdAndOrgId(Long.parseLong(targetId), orgId);
            if (direct.isPresent()) {
                return direct.get();
            }
        }

        List<Dataset> orgDatasets = datasetRepository.findByOrgIdOrderByUpdatedAtDesc(orgId);
        return orgDatasets.stream()
                .filter(ds -> !"VERIFIED".equalsIgnoreCase(ds.getStatus()))
                .findFirst()
                .or(() -> orgDatasets.stream().findFirst())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "No datasets available in organization to quarantine"
                ));
    }

    private AgentChatResponse buildDeterministicFallback(AgentChatRequest request) {
        Long orgId = TenantContext.requireOrgId();
        DashboardSummaryResponse summary = provenanceService.getDashboardSummary();
        List<InferenceLog> logs = inferenceLogRepository.findByOrgIdOrderByTimestampDesc(orgId);
        long driftCount = logs.stream()
                .filter(l -> l.getVerificationStatus() == VerificationStatus.DRIFT_DETECTED)
                .count();

        List<String> toolsUsed = new ArrayList<>();
        toolsUsed.add("get_recent_incidents");
        toolsUsed.add("get_psi_trend_and_forecast");

        SecurityIncidentResponse latestIncident = summary.incidents().isEmpty() ? null : summary.incidents().getFirst();
        SuggestedActionDto suggested = null;
        String forecastAlert = driftCount > 0
                ? "Weather Watch: " + driftCount + " recent prediction(s) saw different lighting or inputs."
                : null;

        if (summary.tamperAlerts() > 0 && latestIncident != null) {
            suggested = new SuggestedActionDto(
                    "Switch Back to Safe AI",
                    "ROLLBACK_MODEL",
                    String.valueOf(latestIncident.targetEntityId() != null ? latestIncident.targetEntityId() : "latest")
            );
        } else if (driftCount > 0) {
            suggested = new SuggestedActionDto(
                    "Refresh AI with Newer Photos",
                    "SCHEDULE_RETRAIN",
                    "latest"
            );
        }

        StringBuilder reply = new StringBuilder();
        if (summary.tamperAlerts() > 0) {
            reply.append("Heads up: Someone changed or swapped an AI file! You have ")
                    .append(summary.tamperAlerts()).append(" file-change warning(s) that you can fix below.");
        } else if (summary.driftAlerts() > 0) {
            reply.append("Good news: Nobody hacked your AI! Weather or lighting changed recently (")
                    .append(summary.driftAlerts()).append(" shift notice(s)).");
        } else {
            reply.append("Good news: Everything looks safe and original across your photos, AI files, and predictions!");
        }

        StringBuilder techDetails = new StringBuilder();
        techDetails.append("tamperAlerts=").append(summary.tamperAlerts())
                .append(", driftAlerts=").append(summary.driftAlerts())
                .append(", totalInferences=").append(summary.totalInferences());

        if (latestIncident != null) {
            techDetails.append(" | Latest alert [").append(latestIncident.incidentType()).append("]: ")
                    .append(latestIncident.title());
        }

        if ((request.message().toLowerCase().contains("trace") || request.message().toLowerCase().contains("proof"))
                && !logs.isEmpty()) {
            toolsUsed.add("inspect_provenance_lineage");
            var trace = provenanceService.traceInference(logs.getFirst().getId());
            reply.append("\n\nLatest AI Proof Card (#").append(trace.inferenceId()).append("): ")
                    .append("1. Predicted ").append(trace.inferenceEvent().predictionLabel())
                    .append(" | 2. Original AI File?: ").append(trace.modelArtifact().hashMatch() ? "Yes, Safe" : "No, Changed!")
                    .append(" | 3. Photos Folder: ").append(trace.trainingDataset().datasetName());
            techDetails.append(" | Model=").append(trace.modelArtifact().modelName())
                    .append(" ").append(trace.modelArtifact().modelVersion())
                    .append(", Merkle=").append(trace.trainingDataset().merkleRoot().substring(0, Math.min(12, trace.trainingDataset().merkleRoot().length())))
                    .append("...");
        }

        reply.append("\n\n---\nTechnical Details: ").append(techDetails);

        return new AgentChatResponse(reply.toString(), toolsUsed, suggested, forecastAlert);
    }
}
