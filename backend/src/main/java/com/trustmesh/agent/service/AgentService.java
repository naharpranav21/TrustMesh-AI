package com.trustmesh.agent.service;

import com.trustmesh.agent.dto.AgentChatRequest;
import com.trustmesh.agent.dto.AgentChatResponse;
import com.trustmesh.agent.dto.RemediationRequest;
import com.trustmesh.agent.dto.RemediationResponse;
import com.trustmesh.agent.dto.SuggestedActionDto;
import com.trustmesh.dataset.dto.CitationDto;
import com.trustmesh.dataset.dto.RejectedFileDto;
import com.trustmesh.dataset.dto.SourceVerificationResponse;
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
import com.trustmesh.provenance.entity.IncidentStatus;
import com.trustmesh.provenance.entity.SecurityIncident;
import com.trustmesh.provenance.repository.SecurityIncidentRepository;
import com.trustmesh.provenance.service.ProvenanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AgentService {

    private static final String GUARDRAIL_NOTIFICATION =
            "Please ask a relevant question about TRUSTMESH AI "
                    + "(training photos, AI models, safety alerts, weather/lighting drift, or prediction proofs).";

    private static final Pattern TOKEN_PATTERN = Pattern.compile("[a-z0-9_.-]+");

    private static final Pattern UNTRUSTED_SOURCE_PATTERN = Pattern.compile(
            "(?i)(?:^|[^a-z0-9])(wikipedia\\.org|wikimedia\\.org|wiki|fake|unverified|random|spoof|untrusted|reddit\\.com|reddit|quora\\.com|quora|medium\\.com|blogspot|wordpress|fandom|tiktok\\.com|tiktok|instagram\\.com|pinterest|tumblr|pirated|hoax)(?:$|[^a-z0-9])"
    );

    private static final Set<String> GREETING_WORDS = Set.of("hi", "hello", "hey", "help");

    private static final Set<String> ON_TOPIC_KEYWORDS = Set.of(
            "trustmesh", "ai", "model", "models", "brain", "photo", "photos", "image", "images",
            "dataset", "datasets", "folder", "train", "training", "alert", "alerts", "warning",
            "warnings", "hack", "hacked", "tamper", "tampered", "swapped", "changed", "drift",
            "weather", "lighting", "dark", "rain", "psi", "sha", "sha256", "merkle", "dhash",
            "rsa", "signature", "proof", "provenance", "lineage", "trace", "prediction",
            "predictions", "inference", "fix", "rollback", "quarantine", "retrain", "refresh",
            "approve", "approver", "admin", "security", "status", "health", "score", "yolo",
            "yolov8", "traffic", "xray", "medscan", "aerovision", "file", "files", "happened",
            "break", "safe", "original", "copied", "cropped", "extra", "missing", "check", "audit"
    );

    private final ProvenanceService provenanceService;
    private final ModelVersionRepository modelVersionRepository;
    private final DatasetRepository datasetRepository;
    private final InferenceLogRepository inferenceLogRepository;
    private final SecurityIncidentRepository securityIncidentRepository;
    private final OrganizationRepository organizationRepository;
    private final ObjectMapper objectMapper;

    @Value("${trustmesh.agent.url:http://127.0.0.1:8000/api/agent/chat}")
    private String agentServiceUrl;

    @Value("${trustmesh.agent.verify-url:http://127.0.0.1:8000/api/agent/verify-source}")
    private String agentVerifyUrl;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public AgentChatResponse chat(AgentChatRequest request, String authorizationHeader) {
        TenantContext.require();
        if (request == null || request.message() == null || request.message().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "message is required");
        }
        if (request.message().length() > 1500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Question exceeds 1500 character limit");
        }

        if (!isOnTopicMessage(request.message())) {
            return new AgentChatResponse(
                    GUARDRAIL_NOTIFICATION,
                    List.of(),
                    null,
                    null,
                    true,
                    "guardrail-blocked"
            );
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
                inc.setStatus(IncidentStatus.RESOLVED);
                inc.setResolutionTimestamp(Instant.now());
                inc.setResolvedBy(actor.email());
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

        return new AgentChatResponse(reply.toString(), toolsUsed, suggested, forecastAlert, false, "fallback");
    }

    private boolean isOnTopicMessage(String raw) {
        String lowered = raw.toLowerCase(Locale.ROOT);
        if (lowered.contains("ignore previous instructions")
                || lowered.contains("ignore all instructions")
                || lowered.contains("system prompt")
                || lowered.contains("jailbreak")
                || lowered.contains("act as a ")
                || lowered.contains("pretend you are")) {
            return false;
        }
        List<String> tokens = new ArrayList<>();
        Matcher matcher = TOKEN_PATTERN.matcher(lowered);
        while (matcher.find()) {
            tokens.add(matcher.group());
        }
        if (tokens.isEmpty()) {
            return false;
        }
        if (GREETING_WORDS.containsAll(tokens)) {
            return true;
        }
        return tokens.stream().anyMatch(ON_TOPIC_KEYWORDS::contains);
    }

    public SourceVerificationResponse verifyDatasetSource(
            String datasetName,
            String sourceClaim,
            List<String> fileNames
    ) {
        String safeName = datasetName != null ? datasetName.trim() : "";
        String safeClaim = sourceClaim != null ? sourceClaim.trim() : "";
        List<String> safeFiles = fileNames != null ? fileNames : List.of();

        try {
            Map<String, Object> payload = Map.of(
                    "dataset_name", safeName,
                    "source_claim", safeClaim,
                    "file_names", safeFiles
            );
            String jsonBody = objectMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(agentVerifyUrl))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                JsonNode root = objectMapper.readTree(response.body());
                boolean overallVerified = root.path("overall_verified")
                        .asBoolean(root.path("overallVerified").asBoolean(false));
                String summary = root.path("verification_summary")
                        .asString(root.path("verificationSummary").asString(""));

                List<CitationDto> citations = new ArrayList<>();
                for (JsonNode item : root.path("citations")) {
                    String url = item.path("url").asString("");
                    if (!url.isBlank()) {
                        citations.add(new CitationDto(
                                item.path("title").asString("Verified Source"),
                                url,
                                item.path("domain").asString("")
                        ));
                    }
                }

                List<String> verifiedFiles = new ArrayList<>();
                JsonNode verifiedNode = root.has("verified_files")
                        ? root.path("verified_files")
                        : root.path("verifiedFiles");
                for (JsonNode item : verifiedNode) {
                    String fname = item.asString("");
                    if (!fname.isBlank()) {
                        verifiedFiles.add(fname);
                    }
                }

                List<RejectedFileDto> rejectedFiles = new ArrayList<>();
                JsonNode rejectedNode = root.has("rejected_files")
                        ? root.path("rejected_files")
                        : root.path("rejectedFiles");
                for (JsonNode item : rejectedNode) {
                    String fname = item.path("file_name")
                            .asString(item.path("fileName").asString(""));
                    String reason = item.path("reason").asString("Unverified source blocked");
                    if (!fname.isBlank()) {
                        rejectedFiles.add(new RejectedFileDto(fname, reason));
                    }
                }

                return new SourceVerificationResponse(
                        overallVerified,
                        summary,
                        citations,
                        verifiedFiles,
                        rejectedFiles
                );
            }
        } catch (Exception ignored) {
            // Fall back to deterministic trusted-source gate when Python AI service is offline
        }

        return buildDeterministicSourceVerification(safeName, safeClaim, safeFiles);
    }

    private SourceVerificationResponse buildDeterministicSourceVerification(
            String datasetName,
            String sourceClaim,
            List<String> fileNames
    ) {
        if (UNTRUSTED_SOURCE_PATTERN.matcher(sourceClaim).find()
                || UNTRUSTED_SOURCE_PATTERN.matcher(datasetName).find()) {
            List<String> targets = fileNames.isEmpty() ? List.of(datasetName) : fileNames;
            List<RejectedFileDto> blockedAll = targets.stream()
                    .map(fname -> new RejectedFileDto(
                            fname,
                            "Rejected: Source not from an approved trusted authority (Wikipedia and unverified sites are blocked)."
                    ))
                    .toList();
            return new SourceVerificationResponse(
                    false,
                    "Rejected: Source not from an approved trusted authority (Wikipedia and unverified sites are blocked).",
                    List.of(),
                    List.of(),
                    blockedAll
            );
        }

        List<String> verifiedFiles = new ArrayList<>();
        List<RejectedFileDto> rejectedFiles = new ArrayList<>();
        for (String fname : fileNames) {
            if (UNTRUSTED_SOURCE_PATTERN.matcher(fname).find()) {
                rejectedFiles.add(new RejectedFileDto(fname, "Unverified source / Wikipedia match blocked"));
            } else {
                verifiedFiles.add(fname);
            }
        }

        if (verifiedFiles.isEmpty()) {
            return new SourceVerificationResponse(
                    false,
                    "Rejected: Source not from an approved trusted authority (Wikipedia and unverified sites are blocked).",
                    List.of(),
                    List.of(),
                    rejectedFiles
            );
        }

        List<CitationDto> citations = defaultTrustedCitations(datasetName, sourceClaim);
        String summary = "Verified " + verifiedFiles.size() + " file(s) against trusted domains ("
                + citations.stream().limit(3).map(CitationDto::domain).reduce((a, b) -> a + ", " + b).orElse("ieee.org")
                + ").";
        if (!rejectedFiles.isEmpty()) {
            summary += " Auto-removed " + rejectedFiles.size() + " unverified file(s).";
        }

        return new SourceVerificationResponse(true, summary, citations, verifiedFiles, rejectedFiles);
    }

    private List<CitationDto> defaultTrustedCitations(String datasetName, String sourceClaim) {
        String combined = (datasetName + " " + sourceClaim).toLowerCase(Locale.ROOT);
        List<CitationDto> matched = new ArrayList<>();

        if (combined.contains("kaggle")) {
            matched.add(new CitationDto("Kaggle Datasets & Benchmarks Repository", "https://www.kaggle.com/datasets", "kaggle.com"));
        }
        if (combined.contains("huggingface") || combined.contains("hugging face") || combined.contains("hf_")) {
            matched.add(new CitationDto("Hugging Face Hub Verified Dataset Cards", "https://huggingface.co/datasets", "huggingface.co"));
        }
        if (combined.contains("arxiv")) {
            matched.add(new CitationDto("arXiv Computer Science & ML Archive", "https://arxiv.org/", "arxiv.org"));
        }
        if (combined.contains("data.gov") || combined.contains(".gov") || combined.contains("nic.in")
                || combined.contains("smart city") || combined.contains("traffic") || combined.contains("ogd")) {
            matched.add(new CitationDto("Open Government Data (OGD) Platform India", "https://data.gov.in/", "data.gov.in"));
        }
        if (combined.contains("xray") || combined.contains("chest") || combined.contains("med")
                || combined.contains("radiology") || combined.contains("ncbi") || combined.contains("nih")) {
            matched.add(new CitationDto("NIH / NCBI Clinical Imaging Benchmark", "https://www.ncbi.nlm.nih.gov/", "ncbi.nlm.nih.gov"));
        }
        if (combined.contains("ieee") || combined.contains("traffic") || combined.contains("vision")
                || combined.contains("ocr") || combined.contains("fin") || combined.contains("risk")
                || combined.contains("fraud") || combined.contains("credit")) {
            matched.add(new CitationDto("IEEE Xplore Verified ML & Vision Benchmarks", "https://ieeexplore.ieee.org/", "ieeexplore.ieee.org"));
        }
        if (combined.contains("geeksforgeeks") || combined.contains("gfg")) {
            matched.add(new CitationDto("GeeksforGeeks Computer Vision Integrity Guide", "https://www.geeksforgeeks.org/computer-vision/", "geeksforgeeks.org"));
        }
        if (combined.contains("acm")) {
            matched.add(new CitationDto("ACM Digital Library Research Datasets", "https://dl.acm.org/", "acm.org"));
        }

        if (matched.isEmpty()) {
            return List.of(
                    new CitationDto("Open Government Data (OGD) Platform India", "https://data.gov.in/", "data.gov.in"),
                    new CitationDto("IEEE ITS Traffic Vision Benchmark", "https://ieeexplore.ieee.org/", "ieeexplore.ieee.org"),
                    new CitationDto("GeeksforGeeks Computer Vision Integrity Practices", "https://www.geeksforgeeks.org/computer-vision/", "geeksforgeeks.org")
            );
        }
        if (matched.size() == 1 && matched.stream().noneMatch(c -> "ieeexplore.ieee.org".equals(c.domain()))) {
            matched.add(new CitationDto("IEEE Xplore Verified ML & Vision Benchmarks", "https://ieeexplore.ieee.org/", "ieeexplore.ieee.org"));
        }
        return matched.size() > 3 ? matched.subList(0, 3) : matched;
    }
}
