package com.trustmesh.config;

import com.trustmesh.auth.entity.AppUser;
import com.trustmesh.auth.entity.Organization;
import com.trustmesh.auth.entity.Role;
import com.trustmesh.auth.repository.AppUserRepository;
import com.trustmesh.auth.repository.OrganizationRepository;
import com.trustmesh.crypto.CryptoUtils;
import com.trustmesh.crypto.CryptoUtils.RsaKeyPairPem;
import com.trustmesh.dataset.dto.CitationDto;
import com.trustmesh.dataset.entity.Dataset;
import com.trustmesh.dataset.entity.DatasetAsset;
import com.trustmesh.dataset.entity.DatasetVersion;
import com.trustmesh.dataset.repository.DatasetRepository;
import com.trustmesh.inference.entity.InferenceLog;
import com.trustmesh.inference.entity.VerificationStatus;
import com.trustmesh.inference.repository.InferenceLogRepository;
import com.trustmesh.model.entity.AiModel;
import com.trustmesh.model.entity.ApprovalStatus;
import com.trustmesh.model.entity.ModelVersion;
import com.trustmesh.model.repository.AiModelRepository;
import com.trustmesh.model.repository.ModelVersionRepository;
import com.trustmesh.provenance.entity.SecurityIncident;
import com.trustmesh.provenance.repository.SecurityIncidentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Component
@ConditionalOnProperty(name = "trustmesh.seed.enabled", havingValue = "true", matchIfMissing = false)
@RequiredArgsConstructor
public class DataSeeder implements ApplicationRunner {

    private static final String DEMO_PASSWORD = "Password123!";

    private final OrganizationRepository organizationRepository;
    private final AppUserRepository userRepository;
    private final DatasetRepository datasetRepository;
    private final AiModelRepository aiModelRepository;
    private final ModelVersionRepository modelVersionRepository;
    private final InferenceLogRepository inferenceLogRepository;
    private final SecurityIncidentRepository securityIncidentRepository;
    private final ObjectMapper objectMapper;

    @Value("${trustmesh.seed.demo-telemetry:false}")
    private boolean seedDemoTelemetry;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (organizationRepository.count() > 0 || datasetRepository.count() > 0) {
            return;
        }

        Instant now = Instant.now();
        String passwordHash = CryptoUtils.hashPassword(DEMO_PASSWORD);

        // =========================================================================
        // COMPANY 1: AeroVision Defense
        // =========================================================================
        RsaKeyPairPem aeroKeys = CryptoUtils.generateRsaKeyPair();
        Organization aeroOrg = organizationRepository.save(Organization.builder()
                .name("AeroVision Defense")
                .slug("aerovision-defense")
                .rsaPublicKey(aeroKeys.publicKeyPem())
                .rsaPrivateKey(aeroKeys.privateKeyPem())
                .createdAt(now.minus(5, ChronoUnit.DAYS))
                .build());

        AppUser aeroAdmin = createSeedUser(aeroOrg.getId(), "Aarav Sharma", "admin@aerovision.ai", passwordHash, Role.ORG_ADMIN, now);
        AppUser aeroEngineer = createSeedUser(aeroOrg.getId(), "Maya Chen", "engineer@aerovision.ai", passwordHash, Role.ML_ENGINEER, now);
        createSeedUser(aeroOrg.getId(), "Rohan Patel", "approver@aerovision.ai", passwordHash, Role.SECURITY_APPROVER, now);

        RsaKeyPairPem medKeys = CryptoUtils.generateRsaKeyPair();
        Organization medOrg = organizationRepository.save(Organization.builder()
                .name("MedScan Diagnostics")
                .slug("medscan-diagnostics")
                .rsaPublicKey(medKeys.publicKeyPem())
                .rsaPrivateKey(medKeys.privateKeyPem())
                .createdAt(now.minus(4, ChronoUnit.DAYS))
                .build());

        AppUser medAdmin = createSeedUser(medOrg.getId(), "Dr. Elena Vance", "admin@medscan.io", passwordHash, Role.ORG_ADMIN, now);
        createSeedUser(medOrg.getId(), "Marcus Reid", "approver@medscan.io", passwordHash, Role.SECURITY_APPROVER, now);

        if (!seedDemoTelemetry) {
            return;
        }

        Dataset finRiskDataset = createSeedDataset(
                aeroOrg.getId(),
                aeroAdmin.getId(),
                "fin-risk-train",
                "engineer@aerovision.ai",
                now.minus(3, ChronoUnit.DAYS),
                List.of("risk_batch_01.png", "risk_batch_02.png", "risk_batch_03.png")
        );
        Dataset claimsVisionDataset = createSeedDataset(
                aeroOrg.getId(),
                aeroEngineer.getId(),
                "claims-vision-ocr",
                "engineer@aerovision.ai",
                now.minus(2, ChronoUnit.DAYS),
                List.of("claim_scan_01.png", "claim_scan_02.png", "claim_scan_03.png")
        );

        DatasetVersion finRiskV1 = finRiskDataset.getVersions().getFirst();
        DatasetVersion claimsV1 = claimsVisionDataset.getVersions().getFirst();

        String creditHash = CryptoUtils.sha256("credit-scorer-v2.4.0-weights".getBytes(StandardCharsets.UTF_8));
        String claimsHash = CryptoUtils.sha256("claims-vision-ocr-v3.1.0-weights".getBytes(StandardCharsets.UTF_8));
        String fraudHash = CryptoUtils.sha256("fraud-gnn-prod-v1.9.3-weights".getBytes(StandardCharsets.UTF_8));
        String tamperedFraudHash = CryptoUtils.sha256("fraud-gnn-prod-untrusted-weights".getBytes(StandardCharsets.UTF_8));

        ModelVersion creditScorer = createSeedModelVersion(
                aeroOrg,
                aeroEngineer.getId(),
                "credit-scorer",
                "v2.4.0",
                finRiskV1,
                creditHash,
                true,
                "GradientBoost-TabNet-v2",
                "engineer@aerovision.ai",
                ApprovalStatus.APPROVED,
                now.minus(36, ChronoUnit.HOURS)
        );
        ModelVersion claimsModel = createSeedModelVersion(
                aeroOrg,
                aeroEngineer.getId(),
                "claims-vision-ocr",
                "v3.1.0",
                claimsV1,
                claimsHash,
                true,
                "ViT-OCR-Base-12L",
                "engineer@aerovision.ai",
                ApprovalStatus.APPROVED,
                now.minus(24, ChronoUnit.HOURS)
        );
        ModelVersion fraudModel = createSeedModelVersion(
                aeroOrg,
                aeroEngineer.getId(),
                "fraud-gnn-prod",
                "v1.9.3",
                finRiskV1,
                fraudHash,
                false,
                "GraphSAGE-EdgeConv-3L",
                "approver@aerovision.ai",
                ApprovalStatus.FLAGGED,
                now.minus(18, ChronoUnit.HOURS)
        );

        securityIncidentRepository.save(SecurityIncident.builder()
                .orgId(aeroOrg.getId())
                .createdByUserId(aeroAdmin.getId())
                .incidentType("TAMPER")
                .severity("CRITICAL")
                .targetEntityType("MODEL_VERSION")
                .targetEntityId(fraudModel.getId())
                .actor("approver@aerovision.ai")
                .title("Model artifact integrity mismatch on fraud-gnn-prod (v1.9.3)")
                .description("Expected SHA-256 " + fraudHash + ", observed " + tamperedFraudHash)
                .resolved(false)
                .timestamp(now.minus(6, ChronoUnit.HOURS))
                .build());

        double[] creditConfidences = {0.95, 0.94, 0.93, 0.96, 0.94, 0.95, 0.92, 0.94};
        double[] creditBrightness = {126.4, 128.1, 125.7, 129.0, 127.3, 126.8, 128.5, 127.0};
        for (int i = 0; i < creditConfidences.length; i++) {
            saveSeedInference(
                    aeroOrg.getId(),
                    aeroEngineer.getId(),
                    creditScorer.getId(),
                    creditHash,
                    "credit-input-" + i,
                    creditBrightness[i],
                    i % 3 == 0 ? "MEDIUM_RISK" : "LOW_RISK",
                    creditConfidences[i],
                    i % 2 == 0 ? "prod-us-east-1a" : "prod-us-east-1b",
                    VerificationStatus.TRUSTED,
                    now.minus(180 - (i * 15L), ChronoUnit.MINUTES)
            );
        }

        double[] claimsConfidences = {0.91, 0.93, 0.90, 0.92};
        double[] claimsBrightness = {140.2, 142.5, 139.8, 141.0};
        for (int i = 0; i < claimsConfidences.length; i++) {
            saveSeedInference(
                    aeroOrg.getId(),
                    aeroEngineer.getId(),
                    claimsModel.getId(),
                    claimsHash,
                    "claims-input-" + i,
                    claimsBrightness[i],
                    "VALID_CLAIM",
                    claimsConfidences[i],
                    "prod-ap-south-1",
                    VerificationStatus.TRUSTED,
                    now.minus(120 - (i * 15L), ChronoUnit.MINUTES)
            );
        }

        InferenceLog driftLog1 = saveSeedInference(
                aeroOrg.getId(),
                aeroEngineer.getId(),
                creditScorer.getId(),
                creditHash,
                "credit-drift-input-1",
                194.2,
                "REVIEW_QUEUE",
                0.61,
                "prod-us-east-1b",
                VerificationStatus.DRIFT_DETECTED,
                now.minus(35, ChronoUnit.MINUTES)
        );
        securityIncidentRepository.save(SecurityIncident.builder()
                .orgId(aeroOrg.getId())
                .createdByUserId(aeroEngineer.getId())
                .incidentType("DRIFT")
                .severity("MEDIUM")
                .targetEntityType("INFERENCE_LOG")
                .targetEntityId(driftLog1.getId())
                .actor("prod-us-east-1b")
                .title("Statistical shift detected on credit-scorer (v2.4.0)")
                .description("Statistical shift detected — requires review, not auto-classified as attack. Confidence (0.61) deviated >2.5σ from baseline.")
                .resolved(false)
                .timestamp(now.minus(35, ChronoUnit.MINUTES))
                .build());

        InferenceLog driftLog2 = saveSeedInference(
                aeroOrg.getId(),
                aeroEngineer.getId(),
                claimsModel.getId(),
                claimsHash,
                "claims-drift-input-2",
                206.8,
                "MANUAL_AUDIT",
                0.58,
                "prod-ap-south-1",
                VerificationStatus.DRIFT_DETECTED,
                now.minus(20, ChronoUnit.MINUTES)
        );
        securityIncidentRepository.save(SecurityIncident.builder()
                .orgId(aeroOrg.getId())
                .createdByUserId(aeroEngineer.getId())
                .incidentType("DRIFT")
                .severity("MEDIUM")
                .targetEntityType("INFERENCE_LOG")
                .targetEntityId(driftLog2.getId())
                .actor("prod-ap-south-1")
                .title("Statistical shift detected on claims-vision-ocr (v3.1.0)")
                .description("Statistical shift detected — requires review, not auto-classified as attack. Brightness mean (206.8) and confidence (0.58) deviated >2.5σ.")
                .resolved(false)
                .timestamp(now.minus(20, ChronoUnit.MINUTES))
                .build());

        saveSeedInference(
                aeroOrg.getId(),
                aeroEngineer.getId(),
                fraudModel.getId(),
                tamperedFraudHash,
                "fraud-tamper-input-1",
                133.4,
                "APPROVE_TXN",
                0.98,
                "edge-eu-west-2",
                VerificationStatus.MODEL_MISMATCH,
                now.minus(8, ChronoUnit.MINUTES)
        );
        securityIncidentRepository.save(SecurityIncident.builder()
                .orgId(aeroOrg.getId())
                .createdByUserId(aeroEngineer.getId())
                .incidentType("TAMPER")
                .severity("CRITICAL")
                .targetEntityType("MODEL_VERSION")
                .targetEntityId(fraudModel.getId())
                .actor("edge-eu-west-2")
                .title("Unauthorized runtime model hash on fraud-gnn-prod (v1.9.3)")
                .description("Runtime execution fingerprint " + tamperedFraudHash + " does not match registered SHA-256 " + fraudHash)
                .resolved(false)
                .timestamp(now.minus(8, ChronoUnit.MINUTES))
                .build());

        // =========================================================================
        // COMPANY 2: MedScan Diagnostics (Strictly isolated tenant)
        // =========================================================================
        Dataset medDataset = createSeedDataset(
                medOrg.getId(),
                medAdmin.getId(),
                "chest-xray-triage",
                "admin@medscan.io",
                now.minus(2, ChronoUnit.DAYS),
                List.of("xray_lung_01.png", "xray_lung_02.png", "xray_lung_03.png")
        );
        DatasetVersion medDatasetV1 = medDataset.getVersions().getFirst();

        String medModelHash = CryptoUtils.sha256("radiology-triage-vit-v1.0.0-weights".getBytes(StandardCharsets.UTF_8));
        ModelVersion medModel = createSeedModelVersion(
                medOrg,
                medAdmin.getId(),
                "radiology-triage-vit",
                "v1.0.0",
                medDatasetV1,
                medModelHash,
                true,
                "ViT-Med-Chest-16L",
                "admin@medscan.io",
                ApprovalStatus.APPROVED,
                now.minus(12, ChronoUnit.HOURS)
        );

        saveSeedInference(
                medOrg.getId(),
                medAdmin.getId(),
                medModel.getId(),
                medModelHash,
                "medscan-xray-clean-01",
                118.6,
                "NORMAL_SCAN",
                0.97,
                "clinic-eu-central-1",
                VerificationStatus.TRUSTED,
                now.minus(10, ChronoUnit.MINUTES)
        );
    }

    private AppUser createSeedUser(
            Long orgId,
            String fullName,
            String email,
            String passwordHash,
            Role role,
            Instant timestamp
    ) {
        return userRepository.save(AppUser.builder()
                .orgId(orgId)
                .fullName(fullName)
                .email(email)
                .passwordHash(passwordHash)
                .role(role)
                .createdAt(timestamp)
                .build());
    }

    private Dataset createSeedDataset(
            Long orgId,
            Long userId,
            String name,
            String contributor,
            Instant timestamp,
            List<String> fileNames
    ) {
        Dataset dataset = Dataset.builder()
                .orgId(orgId)
                .createdByUserId(userId)
                .name(name)
                .status("VERIFIED")
                .createdAt(timestamp)
                .updatedAt(timestamp)
                .build();

        DatasetVersion version = DatasetVersion.builder()
                .dataset(dataset)
                .versionNumber(1)
                .versionTag("v1")
                .contributor(contributor)
                .createdAt(timestamp)
                .build();

        List<CitationDto> citations = buildSeedCitations(name);
        version.setSourceClaim(buildSeedClaim(name));
        version.setVerificationStatus("AI_VERIFIED");
        version.setVerificationSummary("Verified against trusted benchmarks ("
                + String.join(", ", citations.stream().map(CitationDto::domain).toList()) + ").");
        try {
            version.setCitationsJson(objectMapper.writeValueAsString(citations));
        } catch (Exception ignored) {
            version.setCitationsJson("[]");
        }

        List<String> assetHashes = fileNames.stream()
                .map(fileName -> CryptoUtils.sha256((orgId + ":" + name + ":" + fileName).getBytes(StandardCharsets.UTF_8)))
                .toList();

        for (int i = 0; i < fileNames.size(); i++) {
            String fileName = fileNames.get(i);
            String sha256 = assetHashes.get(i);
            CitationDto citation = citations.get(i % citations.size());
            version.getAssets().add(DatasetAsset.builder()
                    .datasetVersion(version)
                    .fileName(fileName)
                    .sha256Hash(sha256)
                    .perceptualHash(sha256.substring(0, 16))
                    .fileSize(4096L + (i * 512L))
                    .citationUrl(citation.url())
                    .citationDomain(citation.domain())
                    .build());
        }

        version.setMerkleRoot(CryptoUtils.computeMerkleRoot(assetHashes));
        dataset.getVersions().add(version);
        return datasetRepository.save(dataset);
    }

    private String buildSeedClaim(String datasetName) {
        String lowered = datasetName.toLowerCase();
        if (lowered.contains("xray") || lowered.contains("chest")) {
            return "Clinical chest radiography dataset validated against NIH NCBI and IEEE medical imaging guidelines";
        }
        if (lowered.contains("fin") || lowered.contains("risk")) {
            return "Open government financial risk telemetry and IEEE fraud benchmark dataset";
        }
        return "Document OCR & vision benchmark sourced from IEEE Xplore, data.gov.in, and GeeksforGeeks";
    }

    private List<CitationDto> buildSeedCitations(String datasetName) {
        String lowered = datasetName.toLowerCase();
        if (lowered.contains("xray") || lowered.contains("chest")) {
            return List.of(
                    new CitationDto("NIH / NCBI Clinical Chest X-Ray Archive", "https://www.ncbi.nlm.nih.gov/", "ncbi.nlm.nih.gov"),
                    new CitationDto("IEEE Transactions on Medical Imaging", "https://ieeexplore.ieee.org/", "ieeexplore.ieee.org"),
                    new CitationDto("GeeksforGeeks Medical Computer Vision Guide", "https://www.geeksforgeeks.org/computer-vision/", "geeksforgeeks.org")
            );
        }
        return List.of(
                new CitationDto("Open Government Data (OGD) Platform India", "https://data.gov.in/", "data.gov.in"),
                new CitationDto("IEEE Xplore Verified ML & Vision Benchmarks", "https://ieeexplore.ieee.org/", "ieeexplore.ieee.org"),
                new CitationDto("GeeksforGeeks Dataset Validation Practices", "https://www.geeksforgeeks.org/machine-learning/", "geeksforgeeks.org")
        );
    }

    private ModelVersion createSeedModelVersion(
            Organization org,
            Long userId,
            String modelName,
            String versionTag,
            DatasetVersion linkedDataset,
            String sha256,
            boolean signWithOrgKey,
            String architectureMeta,
            String contributor,
            ApprovalStatus approvalStatus,
            Instant createdAt
    ) {
        AiModel aiModel = aiModelRepository.save(AiModel.builder()
                .orgId(org.getId())
                .createdByUserId(userId)
                .modelName(modelName)
                .createdAt(createdAt)
                .build());

        String signature = null;
        String publicKeyPem = null;
        boolean signatureVerified = false;
        if (signWithOrgKey) {
            signature = CryptoUtils.signRsa(sha256.getBytes(StandardCharsets.UTF_8), org.getRsaPrivateKey());
            publicKeyPem = org.getRsaPublicKey();
            signatureVerified = true;
        }

        return modelVersionRepository.save(ModelVersion.builder()
                .orgId(org.getId())
                .createdByUserId(userId)
                .aiModel(aiModel)
                .trainingDatasetVersionId(linkedDataset.getId())
                .trainingDatasetLabel(linkedDataset.getDataset().getName() + " · " + linkedDataset.getVersionTag())
                .modelName(modelName)
                .versionTag(versionTag)
                .sha256Fingerprint(sha256)
                .digitalSignature(signature)
                .publicKeyPem(publicKeyPem)
                .signatureVerified(signatureVerified)
                .architectureMeta(architectureMeta)
                .contributor(contributor)
                .approvalStatus(approvalStatus)
                .createdAt(createdAt)
                .build());
    }

    private InferenceLog saveSeedInference(
            Long orgId,
            Long userId,
            Long modelVersionId,
            String modelFingerprintUsed,
            String inputSeed,
            double brightnessMean,
            String prediction,
            double confidence,
            String executionEnv,
            VerificationStatus status,
            Instant timestamp
    ) {
        return inferenceLogRepository.save(InferenceLog.builder()
                .orgId(orgId)
                .createdByUserId(userId)
                .inputImageHash(CryptoUtils.sha256(inputSeed.getBytes(StandardCharsets.UTF_8)))
                .inputBrightnessMean(brightnessMean)
                .outputPrediction(prediction)
                .confidenceScore(confidence)
                .modelVersionId(modelVersionId)
                .modelFingerprintUsed(modelFingerprintUsed)
                .executionEnv(executionEnv)
                .verificationStatus(status)
                .timestamp(timestamp)
                .build());
    }
}
