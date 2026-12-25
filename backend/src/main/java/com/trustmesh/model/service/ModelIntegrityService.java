package com.trustmesh.model.service;

import com.trustmesh.auth.entity.Organization;
import com.trustmesh.auth.entity.Role;
import com.trustmesh.auth.repository.OrganizationRepository;
import com.trustmesh.auth.security.AuthenticatedUser;
import com.trustmesh.auth.security.TenantContext;
import com.trustmesh.crypto.CryptoUtils;
import com.trustmesh.dataset.entity.DatasetVersion;
import com.trustmesh.dataset.repository.DatasetVersionRepository;
import com.trustmesh.model.dto.ModelIntegrityResponse;
import com.trustmesh.model.dto.ModelVerificationRecordResponse;
import com.trustmesh.model.dto.ModelVersionResponse;
import com.trustmesh.model.dto.RegisterModelRequest;
import com.trustmesh.model.entity.AiModel;
import com.trustmesh.model.entity.ApprovalStatus;
import com.trustmesh.model.entity.ModelVerificationRecord;
import com.trustmesh.model.entity.ModelVersion;
import com.trustmesh.model.repository.AiModelRepository;
import com.trustmesh.model.repository.ModelVerificationRecordRepository;
import com.trustmesh.model.repository.ModelVersionRepository;
import com.trustmesh.provenance.entity.SecurityIncident;
import com.trustmesh.provenance.repository.SecurityIncidentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class ModelIntegrityService {

    private final AiModelRepository aiModelRepository;
    private final ModelVersionRepository modelVersionRepository;
    private final ModelVerificationRecordRepository verificationRecordRepository;
    private final DatasetVersionRepository datasetVersionRepository;
    private final SecurityIncidentRepository securityIncidentRepository;
    private final OrganizationRepository organizationRepository;

    @Transactional(readOnly = true)
    public List<ModelVersionResponse> listModels() {
        Long orgId = TenantContext.requireOrgId();
        return modelVersionRepository.findByOrgIdOrderByCreatedAtDesc(orgId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public ModelVersionResponse getModel(Long versionId) {
        ModelVersion version = findVersionOrThrow(versionId, TenantContext.requireOrgId());
        return toResponse(version);
    }

    @Transactional
    public ModelVersionResponse registerModel(RegisterModelRequest request, MultipartFile artifactFile) {
        TenantContext.requireWriteAccess();
        Long orgId = TenantContext.requireOrgId();
        Long userId = TenantContext.requireUserId();

        String modelName = firstNonBlank(request.modelName(), request.name());
        String versionTag = firstNonBlank(request.versionTag(), null);
        if (modelName == null || versionTag == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "modelName and versionTag are required");
        }

        if (modelVersionRepository
                .findByOrgIdAndModelNameIgnoreCaseAndVersionTagIgnoreCase(orgId, modelName, versionTag)
                .isPresent()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Model version already exists: " + modelName + " " + versionTag
            );
        }

        String sha256Fingerprint;
        if (artifactFile != null && !artifactFile.isEmpty()) {
            sha256Fingerprint = hashStream(artifactFile);
        } else {
            String suppliedHash = firstNonBlank(request.sha256Fingerprint(), request.sha256());
            if (suppliedHash == null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Either a model artifact file or sha256Fingerprint is required"
                );
            }
            String normalizedHex = suppliedHash.trim().toLowerCase(Locale.ROOT);
            if (!normalizedHex.matches("^[a-f0-9]{64}$")) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "sha256Fingerprint must be a valid 64-character hexadecimal SHA-256 digest"
                );
            }
            sha256Fingerprint = normalizedHex;
        }

        boolean signatureSupplied = request.digitalSignature() != null && !request.digitalSignature().isBlank();
        boolean signatureVerified = false;
        if (signatureSupplied) {
            signatureVerified = verifyOptionalSignature(
                    artifactFile,
                    sha256Fingerprint,
                    request.digitalSignature(),
                    request.publicKeyPem()
            );
            if (!signatureVerified) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Invalid RSA digital signature for model artifact"
                );
            }
        }

        DatasetVersion linkedDatasetVersion = resolveDatasetVersion(
                orgId,
                request.trainingDatasetVersionId(),
                firstNonBlank(request.trainingDatasetVersion(), request.datasetVersion())
        );

        String datasetLabel = linkedDatasetVersion != null
                ? linkedDatasetVersion.getDataset().getName() + " · " + linkedDatasetVersion.getVersionTag()
                : firstNonBlank(request.trainingDatasetVersion(), request.datasetVersion());

        AiModel aiModel = aiModelRepository.findByOrgIdAndModelNameIgnoreCase(orgId, modelName)
                .orElseGet(() -> aiModelRepository.save(AiModel.builder()
                        .orgId(orgId)
                        .createdByUserId(userId)
                        .modelName(modelName)
                        .createdAt(Instant.now())
                        .build()));

        ModelVersion version = ModelVersion.builder()
                .orgId(orgId)
                .createdByUserId(userId)
                .aiModel(aiModel)
                .trainingDatasetVersionId(linkedDatasetVersion != null ? linkedDatasetVersion.getId() : null)
                .trainingDatasetLabel(datasetLabel != null ? datasetLabel : "unlinked")
                .modelName(modelName)
                .versionTag(versionTag)
                .sha256Fingerprint(sha256Fingerprint)
                .digitalSignature(trimOrNull(request.digitalSignature()))
                .publicKeyPem(trimOrNull(request.publicKeyPem()))
                .signatureVerified(signatureVerified)
                .architectureMeta(trimOrNull(request.architectureMeta()))
                .contributor(firstNonBlank(request.contributor(), TenantContext.require().email()))
                .approvalStatus(ApprovalStatus.PENDING)
                .createdAt(Instant.now())
                .build();

        ModelVersion saved = modelVersionRepository.save(version);
        return toResponse(saved);
    }

    @Transactional
    public ModelVersionResponse approveModel(Long versionId) {
        TenantContext.requireRole(Role.SECURITY_APPROVER, Role.ORG_ADMIN);
        Long orgId = TenantContext.requireOrgId();
        ModelVersion version = findVersionOrThrow(versionId, orgId);

        Organization org = organizationRepository.findById(orgId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));

        byte[] payload = version.getSha256Fingerprint().getBytes(StandardCharsets.UTF_8);
        String signature = CryptoUtils.signRsa(payload, org.getRsaPrivateKey());
        boolean verified = CryptoUtils.verifyRsaSignature(payload, signature, org.getRsaPublicKey());

        version.setDigitalSignature(signature);
        version.setPublicKeyPem(org.getRsaPublicKey());
        version.setSignatureVerified(verified);
        version.setApprovalStatus(ApprovalStatus.APPROVED);
        ModelVersion saved = modelVersionRepository.save(version);
        return toResponse(saved);
    }

    @Transactional
    public ModelIntegrityResponse verifyIntegrity(Long versionId, MultipartFile file, String suppliedSha256) {
        TenantContext.requireWriteAccess();
        AuthenticatedUser actor = TenantContext.require();
        Long orgId = actor.orgId();
        ModelVersion version = findVersionOrThrow(versionId, orgId);

        String actualSha256;
        String source;
        if (file != null && !file.isEmpty()) {
            actualSha256 = hashStream(file);
            source = "MANUAL_UPLOAD";
        } else if (suppliedSha256 != null && !suppliedSha256.isBlank()) {
            String normalizedHex = suppliedSha256.trim().toLowerCase(Locale.ROOT);
            if (!normalizedHex.matches("^[a-f0-9]{64}$")) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "sha256 must be a valid 64-character hexadecimal SHA-256 digest"
                );
            }
            actualSha256 = normalizedHex;
            source = "API_DIGEST";
        } else {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Provide a deployed model file or sha256 digest to verify integrity"
            );
        }

        return evaluateAndRecordVerification(
                orgId,
                actor.userId(),
                actor.email(),
                version,
                actualSha256,
                source,
                null
        );
    }

    @Transactional
    public ModelIntegrityResponse evaluateAndRecordVerification(
            Long orgId,
            Long actorUserId,
            String actorEmail,
            ModelVersion version,
            String observedSha256,
            String source,
            String customReason
    ) {
        Instant now = Instant.now();
        boolean matched = version.getSha256Fingerprint().equalsIgnoreCase(observedSha256);

        if (matched) {
            // Matching fingerprint must NOT auto-approve a PENDING/FLAGGED model or clear existing security alerts.
            ModelVerificationRecord record = verificationRecordRepository.save(ModelVerificationRecord.builder()
                    .orgId(orgId)
                    .modelVersionId(version.getId())
                    .modelName(version.getModelName())
                    .modelVersion(version.getVersionTag())
                    .registeredFingerprint(version.getSha256Fingerprint())
                    .observedFingerprint(observedSha256)
                    .verificationTimestamp(now)
                    .userId(actorUserId)
                    .verifiedBy(actorEmail != null && !actorEmail.isBlank() ? actorEmail : "system")
                    .verificationResult("MATCH")
                    .approvalStatus(version.getApprovalStatus().name())
                    .incidentId(null)
                    .source(source)
                    .build());

            return new ModelIntegrityResponse(
                    record.getId(),
                    version.getId(),
                    version.getModelName(),
                    version.getVersionTag(),
                    true,
                    true,
                    "VERIFIED",
                    version.getApprovalStatus().name(),
                    version.getSha256Fingerprint(),
                    observedSha256,
                    "Deployed artifact matches registered SHA-256 fingerprint.",
                    null,
                    record.getVerificationTimestamp()
            );
        }

        version.setApprovalStatus(ApprovalStatus.FLAGGED);
        modelVersionRepository.save(version);

        String incidentTitle = "WATCH_SERVICE".equals(source)
                ? "WatchService detected model file integrity mismatch on " + version.getModelName() + " (" + version.getVersionTag() + ")"
                : "Deployed model artifact mismatch on " + version.getModelName() + " (" + version.getVersionTag() + ")";
        String description = (customReason != null && !customReason.isBlank())
                ? customReason
                : "Expected SHA-256 " + version.getSha256Fingerprint() + ", observed " + observedSha256;

        SecurityIncident incident = securityIncidentRepository.save(SecurityIncident.builder()
                .orgId(orgId)
                .createdByUserId(actorUserId)
                .incidentType("TAMPER")
                .severity("CRITICAL")
                .targetEntityType("MODEL_VERSION")
                .targetEntityId(version.getId())
                .actor(actorEmail != null && !actorEmail.isBlank() ? actorEmail : version.getContributor())
                .title(incidentTitle)
                .description(description)
                .resolved(false)
                .timestamp(now)
                .build());

        ModelVerificationRecord record = verificationRecordRepository.save(ModelVerificationRecord.builder()
                .orgId(orgId)
                .modelVersionId(version.getId())
                .modelName(version.getModelName())
                .modelVersion(version.getVersionTag())
                .registeredFingerprint(version.getSha256Fingerprint())
                .observedFingerprint(observedSha256)
                .verificationTimestamp(now)
                .userId(actorUserId)
                .verifiedBy(actorEmail != null && !actorEmail.isBlank() ? actorEmail : "system")
                .verificationResult("MISMATCH")
                .approvalStatus(ApprovalStatus.FLAGGED.name())
                .incidentId(incident.getId())
                .source(source)
                .build());

        return new ModelIntegrityResponse(
                record.getId(),
                version.getId(),
                version.getModelName(),
                version.getVersionTag(),
                false,
                false,
                "TAMPER",
                ApprovalStatus.FLAGGED.name(),
                version.getSha256Fingerprint(),
                observedSha256,
                "SHA-256 fingerprint mismatch detected — model flagged and TAMPER incident recorded.",
                incident.getId(),
                record.getVerificationTimestamp()
        );
    }

    @Transactional(readOnly = true)
    public List<ModelVerificationRecordResponse> listModelHistory(Long versionId) {
        Long orgId = TenantContext.requireOrgId();
        findVersionOrThrow(versionId, orgId);
        return verificationRecordRepository
                .findByOrgIdAndModelVersionIdOrderByVerificationTimestampDesc(orgId, versionId)
                .stream()
                .map(this::toHistoryResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ModelVerificationRecordResponse> listAllOrgHistory() {
        Long orgId = TenantContext.requireOrgId();
        return verificationRecordRepository
                .findByOrgIdOrderByVerificationTimestampDesc(orgId)
                .stream()
                .map(this::toHistoryResponse)
                .toList();
    }

    @Transactional
    public void deleteModel(Long versionId) {
        TenantContext.requireWriteAccess();
        ModelVersion version = findVersionOrThrow(versionId, TenantContext.requireOrgId());
        modelVersionRepository.delete(version);
    }

    private ModelVersion findVersionOrThrow(Long versionId, Long orgId) {
        return modelVersionRepository.findByIdAndOrgId(versionId, orgId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Model version not found: " + versionId
                ));
    }

    private boolean verifyOptionalSignature(
            MultipartFile file,
            String sha256Fingerprint,
            String digitalSignature,
            String publicKeyPem
    ) {
        if (digitalSignature == null || digitalSignature.isBlank()
                || publicKeyPem == null || publicKeyPem.isBlank()) {
            return false;
        }
        if (file != null && !file.isEmpty()) {
            try (InputStream in = file.getInputStream()) {
                byte[] bytes = in.readAllBytes();
                if (CryptoUtils.verifyRsaSignature(bytes, digitalSignature, publicKeyPem)) {
                    return true;
                }
            } catch (IOException ignored) {
                return false;
            }
        }
        return CryptoUtils.verifyRsaSignature(
                sha256Fingerprint.getBytes(StandardCharsets.UTF_8),
                digitalSignature,
                publicKeyPem
        );
    }

    private DatasetVersion resolveDatasetVersion(Long orgId, Long trainingDatasetVersionId, String label) {
        if (trainingDatasetVersionId != null) {
            DatasetVersion dv = datasetVersionRepository.findById(trainingDatasetVersionId)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND,
                            "Training dataset version not found: " + trainingDatasetVersionId
                    ));
            if (!orgId.equals(dv.getDataset().getOrgId())) {
                throw new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Training dataset version not found: " + trainingDatasetVersionId
                );
            }
            return dv;
        }

        if (label == null || label.isBlank()) {
            return null;
        }

        String trimmed = label.trim();
        if (trimmed.chars().allMatch(Character::isDigit)) {
            Optional<DatasetVersion> byNumericId = datasetVersionRepository.findById(Long.parseLong(trimmed));
            if (byNumericId.isPresent() && orgId.equals(byNumericId.get().getDataset().getOrgId())) {
                return byNumericId.get();
            }
        }

        String[] parts = trimmed.split("\\s*[·:]\\s*|\\s+@\\s+");
        if (parts.length == 2) {
            return datasetVersionRepository
                    .findByDatasetNameIgnoreCaseAndVersionTagIgnoreCase(parts[0].trim(), parts[1].trim())
                    .filter(dv -> orgId.equals(dv.getDataset().getOrgId()))
                    .orElse(null);
        }

        return null;
    }

    private ModelVersionResponse toResponse(ModelVersion version) {
        DatasetVersion linkedDataset = version.getTrainingDatasetVersionId() != null
                ? datasetVersionRepository.findById(version.getTrainingDatasetVersionId()).orElse(null)
                : null;

        String linkedLabel = linkedDataset != null
                ? linkedDataset.getDataset().getName() + " · " + linkedDataset.getVersionTag()
                : (version.getTrainingDatasetLabel() != null ? version.getTrainingDatasetLabel() : "unlinked");

        String rsaStatusLabel;
        if (version.isSignatureVerified()) {
            rsaStatusLabel = "RSA-2048 Verified";
        } else if (version.getDigitalSignature() != null && !version.getDigitalSignature().isBlank()) {
            rsaStatusLabel = "RSA Signature Mismatch";
        } else {
            rsaStatusLabel = "No Signature Attached";
        }

        return new ModelVersionResponse(
                version.getId(),
                version.getAiModel().getId(),
                version.getModelName(),
                version.getModelName(),
                version.getVersionTag(),
                version.getTrainingDatasetVersionId(),
                linkedLabel,
                linkedDataset != null ? linkedDataset.getDataset().getName() : null,
                linkedDataset != null ? linkedDataset.getMerkleRoot() : null,
                linkedDataset != null ? linkedDataset.getContributor() : null,
                version.getSha256Fingerprint(),
                version.getSha256Fingerprint(),
                version.isSignatureVerified(),
                version.isSignatureVerified(),
                rsaStatusLabel,
                version.getArchitectureMeta(),
                version.getContributor(),
                version.getApprovalStatus().name(),
                version.getApprovalStatus().name(),
                version.getCreatedAt()
        );
    }

    private ModelVerificationRecordResponse toHistoryResponse(ModelVerificationRecord record) {
        return new ModelVerificationRecordResponse(
                record.getId(),
                record.getModelVersionId(),
                record.getModelName(),
                record.getModelVersion(),
                record.getRegisteredFingerprint(),
                record.getObservedFingerprint(),
                record.getVerificationTimestamp(),
                record.getUserId(),
                record.getVerifiedBy(),
                record.getVerificationResult(),
                record.getApprovalStatus(),
                record.getIncidentId(),
                record.getSource()
        );
    }

    private String hashStream(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return CryptoUtils.sha256(in);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to stream uploaded model artifact");
        }
    }

    private String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary.trim();
        }
        if (fallback != null && !fallback.isBlank()) {
            return fallback.trim();
        }
        return null;
    }

    private String trimOrNull(String value) {
        return (value != null && !value.isBlank()) ? value.trim() : null;
    }
}
