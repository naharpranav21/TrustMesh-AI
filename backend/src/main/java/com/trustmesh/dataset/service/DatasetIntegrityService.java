package com.trustmesh.dataset.service;

import com.trustmesh.agent.service.AgentService;
import com.trustmesh.auth.security.TenantContext;
import com.trustmesh.crypto.CryptoUtils;
import com.trustmesh.crypto.ImageFingerprintUtils;
import com.trustmesh.dataset.dto.CitationDto;
import com.trustmesh.dataset.dto.DatasetAssetResponse;
import com.trustmesh.dataset.dto.DatasetComparisonResponse;
import com.trustmesh.dataset.dto.DatasetSummaryResponse;
import com.trustmesh.dataset.dto.DatasetVerificationRecordResponse;
import com.trustmesh.dataset.dto.DatasetVerificationResponse;
import com.trustmesh.dataset.dto.DatasetVersionResponse;
import com.trustmesh.dataset.dto.DiffCategory;
import com.trustmesh.dataset.dto.FileDiffEntry;
import com.trustmesh.dataset.dto.RejectedFileDto;
import com.trustmesh.dataset.dto.SourceVerificationResponse;
import com.trustmesh.dataset.entity.Dataset;
import com.trustmesh.dataset.entity.DatasetAsset;
import com.trustmesh.dataset.entity.DatasetVerificationRecord;
import com.trustmesh.dataset.entity.DatasetVersion;
import com.trustmesh.dataset.repository.DatasetRepository;
import com.trustmesh.dataset.repository.DatasetVerificationRecordRepository;
import com.trustmesh.dataset.repository.DatasetVersionRepository;
import com.trustmesh.provenance.entity.IncidentStatus;
import com.trustmesh.provenance.entity.SecurityIncident;
import com.trustmesh.provenance.repository.SecurityIncidentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DatasetIntegrityService {

    private static final int NEAR_DUPLICATE_MAX_DISTANCE = 5;

    private final DatasetRepository datasetRepository;
    private final DatasetVersionRepository versionRepository;
    private final DatasetVerificationRecordRepository verificationRecordRepository;
    private final AgentService agentService;
    private final SecurityIncidentRepository securityIncidentRepository;
    private final ObjectMapper objectMapper;

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public DatasetSummaryResponse registerDataset(
            String datasetName,
            String contributor,
            List<MultipartFile> files
    ) {
        return registerDataset(datasetName, contributor, null, files);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public DatasetSummaryResponse registerDataset(
            String datasetName,
            String contributor,
            String sourceClaim,
            List<MultipartFile> files
    ) {
        TenantContext.requireWriteAccess();
        Long orgId = TenantContext.requireOrgId();
        Long userId = TenantContext.requireUserId();

        String normalizedName = datasetName != null ? datasetName.trim() : "";
        if (normalizedName.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "datasetName is required");
        }
        if (files == null || files.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At least one file is required");
        }

        String normalizedContributor = normalizeContributor(contributor);
        String normalizedClaim = sourceClaim != null ? sourceClaim.trim() : "";
        Instant now = Instant.now();

        List<FileUploadEntry> uploadEntries = new ArrayList<>(files.size());
        Set<String> seenFileNames = new HashSet<>();
        for (MultipartFile file : files) {
            String fileName = resolveFileName(file);
            if (!seenFileNames.add(fileName)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Duplicate filename in upload batch: " + fileName
                );
            }
            uploadEntries.add(new FileUploadEntry(fileName, readBytes(file)));
        }

        List<String> requestedFileNames = uploadEntries.stream().map(FileUploadEntry::fileName).toList();
        SourceVerificationResponse verification = agentService.verifyDatasetSource(
                normalizedName,
                normalizedClaim,
                requestedFileNames
        );

        List<RejectedFileDto> rejectedFiles = verification.rejectedFiles() != null
                ? verification.rejectedFiles()
                : List.of();
        Set<String> rejectedSet = rejectedFiles.stream()
                .map(r -> r.fileName() != null ? r.fileName().toLowerCase(Locale.ROOT) : "")
                .collect(Collectors.toSet());
        Set<String> verifiedSet = verification.verifiedFiles() != null
                ? verification.verifiedFiles().stream()
                .map(name -> name.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet())
                : Set.of();

        List<FileUploadEntry> acceptedEntries = uploadEntries.stream()
                .filter(entry -> !rejectedSet.contains(entry.fileName().toLowerCase(Locale.ROOT)))
                .filter(entry -> verifiedSet.isEmpty() || verifiedSet.contains(entry.fileName().toLowerCase(Locale.ROOT)))
                .toList();

        List<CitationDto> citations = verification.citations() != null ? verification.citations() : List.of();
        if (!verification.overallVerified() || acceptedEntries.isEmpty() || citations.isEmpty()) {
            String summary = (verification.verificationSummary() != null && !verification.verificationSummary().isBlank())
                    ? verification.verificationSummary()
                    : "Source not from an approved trusted authority (Wikipedia and unverified sites are blocked).";
            securityIncidentRepository.save(SecurityIncident.builder()
                    .orgId(orgId)
                    .createdByUserId(userId)
                    .incidentType("UNVERIFIED_DATA_REJECTED")
                    .severity("HIGH")
                    .targetEntityType("DATASET")
                    .targetEntityId(0L)
                    .actor(normalizedContributor)
                    .title("Rejected unverified dataset upload: " + normalizedName)
                    .description("Source claim: \"" + (normalizedClaim.isBlank() ? "Not specified" : normalizedClaim)
                            + "\" | Rejected files: " + uploadEntries.size() + " | Reason: " + summary)
                    .resolved(false)
                    .timestamp(now)
                    .build());
            throw new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "Data Verification Failed: " + summary + ". Unverified data has been removed and blocked."
            );
        }

        Dataset dataset = datasetRepository.findByOrgIdAndNameIgnoreCase(orgId, normalizedName)
                .orElseGet(() -> Dataset.builder()
                        .orgId(orgId)
                        .createdByUserId(userId)
                        .name(normalizedName)
                        .status("VERIFIED")
                        .createdAt(now)
                        .updatedAt(now)
                        .build());

        int nextVersionNumber = dataset.getVersions().stream()
                .mapToInt(DatasetVersion::getVersionNumber)
                .max()
                .orElse(0) + 1;

        DatasetVersion version = DatasetVersion.builder()
                .dataset(dataset)
                .versionNumber(nextVersionNumber)
                .versionTag("v" + nextVersionNumber)
                .contributor(normalizedContributor)
                .sourceClaim(truncate(normalizedClaim.isBlank() ? "Verified public benchmark dataset" : normalizedClaim, 1000))
                .verificationStatus("AI_VERIFIED")
                .verificationSummary(truncate(verification.verificationSummary(), 1000))
                .citationsJson(truncate(writeCitationsJson(citations), 4000))
                .createdAt(now)
                .build();

        List<ProcessedFile> processedAccepted = computeFingerprintsConcurrently(acceptedEntries);
        List<String> sha256Hashes = new ArrayList<>(processedAccepted.size());
        for (int i = 0; i < processedAccepted.size(); i++) {
            ProcessedFile processed = processedAccepted.get(i);
            sha256Hashes.add(processed.sha256());

            CitationDto assetCitation = citations.get(i % citations.size());
            DatasetAsset asset = DatasetAsset.builder()
                    .datasetVersion(version)
                    .fileName(processed.fileName())
                    .sha256Hash(processed.sha256())
                    .perceptualHash(processed.dHash())
                    .fileSize(processed.fileSize())
                    .citationUrl(truncate(assetCitation.url(), 1000))
                    .citationDomain(truncate(assetCitation.domain(), 255))
                    .build();
            version.getAssets().add(asset);
        }

        version.setMerkleRoot(CryptoUtils.computeMerkleRoot(sha256Hashes));
        dataset.setStatus("VERIFIED");
        dataset.setUpdatedAt(now);
        dataset.getVersions().add(0, version);

        Dataset saved = datasetRepository.save(dataset);
        return toSummaryResponse(saved, rejectedFiles);
    }

    @Transactional
    public DatasetVerificationResponse verifyUpload(
            Long datasetId,
            String contributor,
            List<MultipartFile> files
    ) {
        TenantContext.requireWriteAccess();
        Long orgId = TenantContext.requireOrgId();

        if (files == null || files.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At least one file is required for verification");
        }

        Dataset dataset = datasetRepository.findByIdAndOrgId(datasetId, orgId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset not found: " + datasetId));

        DatasetVersion latestVersion = versionRepository.findTopByDatasetIdOrderByVersionNumberDesc(datasetId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No registered versions for dataset: " + datasetId));

        long startedNs = System.nanoTime();
        List<FileUploadEntry> uploadEntries = new ArrayList<>(files.size());
        for (MultipartFile file : files) {
            uploadEntries.add(new FileUploadEntry(resolveFileName(file), readBytes(file)));
        }

        List<ProcessedFile> candidateFiles = computeFingerprintsConcurrently(uploadEntries);
        List<DatasetAsset> baselineAssets = latestVersion.getAssets();
        List<FileDiffEntry> diffEntries = computeDiff(candidateFiles, baselineAssets);

        List<String> uploadedHashes = candidateFiles.stream().map(ProcessedFile::sha256).toList();
        String actualMerkleRoot = CryptoUtils.computeMerkleRoot(uploadedHashes);
        boolean merkleMatch = latestVersion.getMerkleRoot().equals(actualMerkleRoot);
        long processingTimeMs = Math.max(1L, (System.nanoTime() - startedNs) / 1_000_000L);
        Instant verifiedAt = Instant.now();
        String verifiedBy = normalizeContributor(contributor);

        String updatedStatus = resolveDatasetStatus(merkleMatch, diffEntries);
        dataset.setStatus(updatedStatus);
        dataset.setUpdatedAt(verifiedAt);
        datasetRepository.save(dataset);

        verificationRecordRepository.save(DatasetVerificationRecord.builder()
                .orgId(orgId)
                .datasetId(dataset.getId())
                .datasetName(dataset.getName())
                .versionTag(latestVersion.getVersionTag())
                .merkleMatch(merkleMatch)
                .expectedMerkleRoot(latestVersion.getMerkleRoot())
                .actualMerkleRoot(actualMerkleRoot)
                .unchangedCount(countCategory(diffEntries, DiffCategory.UNCHANGED))
                .modifiedCount(countCategory(diffEntries, DiffCategory.MODIFIED))
                .nearDuplicateCount(countCategory(diffEntries, DiffCategory.NEAR_DUPLICATE))
                .renamedCount(countCategory(diffEntries, DiffCategory.RENAMED))
                .duplicateCount(countCategory(diffEntries, DiffCategory.DUPLICATE))
                .addedCount(countCategory(diffEntries, DiffCategory.ADDED))
                .deletedCount(countCategory(diffEntries, DiffCategory.DELETED))
                .processingTimeMs(processingTimeMs)
                .verifiedBy(verifiedBy)
                .summary(merkleMatch
                        ? "Merkle root and all asset fingerprints matched baseline " + latestVersion.getVersionTag()
                        : "Dataset verification status: " + updatedStatus + " (" + diffEntries.size() + " file entries checked)")
                .verifiedAt(verifiedAt)
                .build());

        boolean hasMismatch = !merkleMatch
                || diffEntries.stream().anyMatch(entry -> entry.category() != DiffCategory.UNCHANGED);
        if (hasMismatch) {
            recordDatasetIntegrityIncidentIfNeeded(
                    orgId,
                    dataset,
                    latestVersion,
                    actualMerkleRoot,
                    verifiedBy,
                    diffEntries,
                    verifiedAt
            );
        }

        return new DatasetVerificationResponse(
                dataset.getId(),
                dataset.getName(),
                latestVersion.getVersionTag(),
                merkleMatch,
                latestVersion.getMerkleRoot(),
                actualMerkleRoot,
                verifiedBy,
                processingTimeMs,
                verifiedAt,
                diffEntries
        );
    }

    @Transactional(readOnly = true)
    public List<DatasetVerificationRecordResponse> listVerificationHistory(Long datasetId) {
        Long orgId = TenantContext.requireOrgId();
        datasetRepository.findByIdAndOrgId(datasetId, orgId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset not found: " + datasetId));

        return verificationRecordRepository.findByOrgIdAndDatasetIdOrderByVerifiedAtDesc(orgId, datasetId).stream()
                .map(rec -> new DatasetVerificationRecordResponse(
                        rec.getId(),
                        rec.getDatasetId(),
                        rec.getDatasetName(),
                        rec.getVersionTag(),
                        rec.isMerkleMatch(),
                        rec.getExpectedMerkleRoot(),
                        rec.getActualMerkleRoot(),
                        rec.getUnchangedCount(),
                        rec.getModifiedCount(),
                        rec.getNearDuplicateCount(),
                        rec.getRenamedCount(),
                        rec.getDuplicateCount(),
                        rec.getAddedCount(),
                        rec.getDeletedCount(),
                        rec.getProcessingTimeMs(),
                        rec.getVerifiedBy(),
                        rec.getSummary(),
                        rec.getVerifiedAt()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public DatasetComparisonResponse compareVersions(Long datasetId, Long baseVersionId, Long targetVersionId) {
        Long orgId = TenantContext.requireOrgId();
        Dataset dataset = datasetRepository.findByIdAndOrgId(datasetId, orgId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset not found: " + datasetId));

        List<DatasetVersion> versions = versionRepository.findByDatasetIdOrderByVersionNumberDesc(datasetId);
        if (versions.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No versions registered for dataset: " + datasetId);
        }

        DatasetVersion target = targetVersionId != null
                ? versions.stream().filter(v -> v.getId().equals(targetVersionId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Target version not found: " + targetVersionId))
                : versions.getFirst();

        DatasetVersion base = baseVersionId != null
                ? versions.stream().filter(v -> v.getId().equals(baseVersionId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Base version not found: " + baseVersionId))
                : versions.getLast();

        long startedNs = System.nanoTime();
        List<ProcessedFile> targetFiles = target.getAssets().stream()
                .map(asset -> new ProcessedFile(
                        asset.getFileName(),
                        asset.getSha256Hash(),
                        asset.getPerceptualHash(),
                        asset.getFileSize()
                ))
                .toList();

        List<FileDiffEntry> diffEntries = computeDiff(targetFiles, base.getAssets());
        long processingTimeMs = Math.max(1L, (System.nanoTime() - startedNs) / 1_000_000L);
        boolean merkleMatch = base.getMerkleRoot().equals(target.getMerkleRoot());

        return new DatasetComparisonResponse(
                dataset.getId(),
                dataset.getName(),
                base.getId(),
                base.getVersionTag(),
                base.getMerkleRoot(),
                target.getId(),
                target.getVersionTag(),
                target.getMerkleRoot(),
                merkleMatch,
                processingTimeMs,
                diffEntries
        );
    }

    @Transactional(readOnly = true)
    public List<DatasetSummaryResponse> listDatasets() {
        Long orgId = TenantContext.requireOrgId();
        return datasetRepository.findByOrgIdOrderByUpdatedAtDesc(orgId).stream()
                .map(this::toSummaryResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public DatasetSummaryResponse getDataset(Long datasetId) {
        Long orgId = TenantContext.requireOrgId();
        Dataset dataset = datasetRepository.findByIdAndOrgId(datasetId, orgId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset not found: " + datasetId));
        return toSummaryResponse(dataset);
    }

    @Transactional(readOnly = true)
    public List<DatasetVersionResponse> listVersions(Long datasetId) {
        Long orgId = TenantContext.requireOrgId();
        datasetRepository.findByIdAndOrgId(datasetId, orgId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset not found: " + datasetId));

        return versionRepository.findByDatasetIdOrderByVersionNumberDesc(datasetId).stream()
                .map(version -> new DatasetVersionResponse(
                        version.getId(),
                        version.getVersionNumber(),
                        version.getVersionTag(),
                        version.getMerkleRoot(),
                        version.getContributor(),
                        version.getAssets().size(),
                        version.getCreatedAt(),
                        version.getAssets().stream()
                                .map(asset -> new DatasetAssetResponse(
                                        asset.getId(),
                                        asset.getFileName(),
                                        asset.getSha256Hash(),
                                        asset.getPerceptualHash(),
                                        asset.getFileSize(),
                                        asset.getCitationUrl(),
                                        asset.getCitationDomain()
                                ))
                                .toList(),
                        version.getSourceClaim(),
                        version.getVerificationStatus(),
                        version.getVerificationSummary(),
                        parseCitations(version.getCitationsJson())
                ))
                .toList();
    }

    @Transactional
    public void deleteDataset(Long datasetId) {
        TenantContext.requireWriteAccess();
        Long orgId = TenantContext.requireOrgId();
        Dataset dataset = datasetRepository.findByIdAndOrgId(datasetId, orgId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset not found: " + datasetId));
        datasetRepository.delete(dataset);
    }

    private NearDuplicateMatch findClosestNearDuplicate(
            String actualSha256,
            String actualDHash,
            List<DatasetAsset> baselineAssets
    ) {
        DatasetAsset closest = null;
        int bestDistance = Integer.MAX_VALUE;

        for (DatasetAsset candidate : baselineAssets) {
            if (actualSha256.equals(candidate.getSha256Hash())) {
                continue;
            }
            int distance = ImageFingerprintUtils.hammingDistance(actualDHash, candidate.getPerceptualHash());
            if (distance <= NEAR_DUPLICATE_MAX_DISTANCE && distance < bestDistance) {
                bestDistance = distance;
                closest = candidate;
            }
        }

        return closest != null ? new NearDuplicateMatch(closest, bestDistance) : null;
    }

    private String resolveDatasetStatus(boolean merkleMatch, List<FileDiffEntry> diffEntries) {
        if (merkleMatch) {
            return "VERIFIED";
        }
        boolean hasTamperSignal = diffEntries.stream()
                .anyMatch(entry -> entry.category() == DiffCategory.MODIFIED
                        || entry.category() == DiffCategory.DELETED);
        return hasTamperSignal ? "FLAGGED" : "DRIFT_DETECTED";
    }

    private DatasetSummaryResponse toSummaryResponse(Dataset dataset) {
        return toSummaryResponse(dataset, List.of());
    }

    private DatasetSummaryResponse toSummaryResponse(Dataset dataset, List<RejectedFileDto> rejectedFiles) {
        List<DatasetVersion> versions = dataset.getVersions();
        DatasetVersion latest = versions.isEmpty() ? null : versions.getFirst();

        return new DatasetSummaryResponse(
                dataset.getId(),
                dataset.getName(),
                versions.size(),
                latest != null ? latest.getMerkleRoot() : "",
                latest != null ? latest.getContributor() : "anonymous",
                dataset.getStatus(),
                dataset.getUpdatedAt(),
                latest != null ? latest.getSourceClaim() : null,
                latest != null ? latest.getVerificationStatus() : null,
                latest != null ? latest.getVerificationSummary() : null,
                latest != null ? parseCitations(latest.getCitationsJson()) : List.of(),
                rejectedFiles != null ? rejectedFiles : List.of()
        );
    }

    private String writeCitationsJson(List<CitationDto> citations) {
        try {
            return objectMapper.writeValueAsString(citations);
        } catch (Exception e) {
            return "[]";
        }
    }

    private List<CitationDto> parseCitations(String citationsJson) {
        if (citationsJson == null || citationsJson.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(citationsJson, new TypeReference<List<CitationDto>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() > maxLen ? value.substring(0, maxLen) : value;
    }

    private byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to read uploaded file: " + resolveFileName(file));
        }
    }

    private String resolveFileName(MultipartFile file) {
        String original = file.getOriginalFilename();
        if (original == null || original.isBlank()) {
            return "unnamed-file";
        }
        String normalized = original.replace('\\', '/');
        String baseName = normalized.substring(normalized.lastIndexOf('/') + 1);
        String sanitized = baseName.replaceAll("[\\p{Cntrl}<>:\"|?*]", "").trim();
        if (sanitized.isEmpty() || ".".equals(sanitized) || "..".equals(sanitized)) {
            return "unnamed-file";
        }
        return sanitized.length() > 255 ? sanitized.substring(0, 255) : sanitized;
    }

    private String normalizeContributor(String contributor) {
        return (contributor != null && !contributor.isBlank()) ? contributor.trim() : "anonymous";
    }

    private List<ProcessedFile> computeFingerprintsConcurrently(List<FileUploadEntry> entries) {
        if (entries.size() <= 1) {
            return entries.stream()
                    .map(entry -> new ProcessedFile(
                            entry.fileName(),
                            CryptoUtils.sha256(entry.bytes()),
                            ImageFingerprintUtils.computePerceptualHash(entry.bytes()),
                            (long) entry.bytes().length
                    ))
                    .toList();
        }

        int poolSize = Math.min(entries.size(), Math.max(2, Runtime.getRuntime().availableProcessors()));
        ExecutorService executor = Executors.newFixedThreadPool(poolSize);
        try {
            List<Callable<ProcessedFile>> tasks = entries.stream()
                    .<Callable<ProcessedFile>>map(entry -> () -> new ProcessedFile(
                            entry.fileName(),
                            CryptoUtils.sha256(entry.bytes()),
                            ImageFingerprintUtils.computePerceptualHash(entry.bytes()),
                            (long) entry.bytes().length
                    ))
                    .toList();

            List<Future<ProcessedFile>> futures = executor.invokeAll(tasks);
            List<ProcessedFile> results = new ArrayList<>(futures.size());
            for (Future<ProcessedFile> future : futures) {
                results.add(future.get());
            }
            return results;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Interrupted while processing dataset files");
        } catch (ExecutionException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to fingerprint uploaded dataset files");
        } finally {
            executor.shutdown();
        }
    }

    private List<FileDiffEntry> computeDiff(List<ProcessedFile> candidateFiles, List<DatasetAsset> baselineAssets) {
        Map<String, DatasetAsset> baselineByName = new LinkedHashMap<>();
        Map<String, List<DatasetAsset>> baselineBySha256 = new LinkedHashMap<>();
        for (DatasetAsset asset : baselineAssets) {
            baselineByName.put(asset.getFileName(), asset);
            baselineBySha256.computeIfAbsent(asset.getSha256Hash(), ignored -> new ArrayList<>()).add(asset);
        }

        Set<Long> matchedBaselineIds = new HashSet<>();
        Map<String, String> batchSeenHashes = new LinkedHashMap<>();
        List<FileDiffEntry> diffEntries = new ArrayList<>();

        for (ProcessedFile file : candidateFiles) {
            String fileName = file.fileName();
            String actualSha256 = file.sha256();
            String actualDHash = file.dHash();

            DatasetAsset exactNameMatch = baselineByName.get(fileName);
            if (exactNameMatch != null) {
                matchedBaselineIds.add(exactNameMatch.getId());
                if (actualSha256.equals(exactNameMatch.getSha256Hash())) {
                    diffEntries.add(new FileDiffEntry(
                            fileName,
                            DiffCategory.UNCHANGED,
                            exactNameMatch.getSha256Hash(),
                            actualSha256,
                            0,
                            "Exact SHA-256 match"
                    ));
                } else {
                    int distance = ImageFingerprintUtils.hammingDistance(actualDHash, exactNameMatch.getPerceptualHash());
                    diffEntries.add(new FileDiffEntry(
                            fileName,
                            DiffCategory.MODIFIED,
                            exactNameMatch.getSha256Hash(),
                            actualSha256,
                            distance,
                            "Exact hash mismatch (dHash distance " + distance + ")"
                    ));
                }
                batchSeenHashes.putIfAbsent(actualSha256, fileName);
                continue;
            }

            List<DatasetAsset> sameHashBaselines = baselineBySha256.get(actualSha256);
            if (sameHashBaselines != null && !sameHashBaselines.isEmpty()) {
                DatasetAsset unmatchedOriginal = sameHashBaselines.stream()
                        .filter(asset -> !matchedBaselineIds.contains(asset.getId()))
                        .findFirst()
                        .orElse(null);

                if (unmatchedOriginal != null) {
                    matchedBaselineIds.add(unmatchedOriginal.getId());
                    diffEntries.add(new FileDiffEntry(
                            fileName,
                            DiffCategory.RENAMED,
                            unmatchedOriginal.getSha256Hash(),
                            actualSha256,
                            0,
                            "Exact SHA-256 match with " + unmatchedOriginal.getFileName() + " (renamed file)"
                    ));
                } else {
                    DatasetAsset firstBaseline = sameHashBaselines.getFirst();
                    diffEntries.add(new FileDiffEntry(
                            fileName,
                            DiffCategory.DUPLICATE,
                            firstBaseline.getSha256Hash(),
                            actualSha256,
                            0,
                            "Exact SHA-256 duplicate of baseline file " + firstBaseline.getFileName()
                    ));
                }
                batchSeenHashes.putIfAbsent(actualSha256, fileName);
                continue;
            }

            String duplicateInBatchOf = batchSeenHashes.get(actualSha256);
            if (duplicateInBatchOf != null) {
                diffEntries.add(new FileDiffEntry(
                        fileName,
                        DiffCategory.DUPLICATE,
                        actualSha256,
                        actualSha256,
                        0,
                        "Exact SHA-256 duplicate of uploaded file " + duplicateInBatchOf
                ));
                continue;
            }
            batchSeenHashes.put(actualSha256, fileName);

            NearDuplicateMatch nearMatch = findClosestNearDuplicate(actualSha256, actualDHash, baselineAssets);
            if (nearMatch != null) {
                matchedBaselineIds.add(nearMatch.asset().getId());
                diffEntries.add(new FileDiffEntry(
                        fileName,
                        DiffCategory.NEAR_DUPLICATE,
                        nearMatch.asset().getSha256Hash(),
                        actualSha256,
                        nearMatch.distance(),
                        "Perceptual dHash match with " + nearMatch.asset().getFileName()
                                + " (Hamming distance " + nearMatch.distance() + ")"
                ));
            } else {
                diffEntries.add(new FileDiffEntry(
                        fileName,
                        DiffCategory.ADDED,
                        "",
                        actualSha256,
                        null,
                        "New file not in baseline"
                ));
            }
        }

        for (DatasetAsset baseline : baselineAssets) {
            if (!matchedBaselineIds.contains(baseline.getId())) {
                diffEntries.add(new FileDiffEntry(
                        baseline.getFileName(),
                        DiffCategory.DELETED,
                        baseline.getSha256Hash(),
                        "",
                        null,
                        "Missing from uploaded batch"
                ));
            }
        }

        return diffEntries;
    }

    private void recordDatasetIntegrityIncidentIfNeeded(
            Long orgId,
            Dataset dataset,
            DatasetVersion latestVersion,
            String actualMerkleRoot,
            String verifiedBy,
            List<FileDiffEntry> diffEntries,
            Instant verifiedAt
    ) {
        List<FileDiffEntry> mismatchedEntries = diffEntries.stream()
                .filter(entry -> entry.category() != DiffCategory.UNCHANGED)
                .sorted(Comparator.comparing(FileDiffEntry::fileName)
                        .thenComparing(e -> e.category().name())
                        .thenComparing(FileDiffEntry::actualHash))
                .toList();

        String diffSignature = mismatchedEntries.stream()
                .map(e -> e.fileName() + ":" + e.category().name() + ":" + e.expectedHash() + ":" + e.actualHash())
                .collect(Collectors.joining("|"));
        String mismatchFingerprint = CryptoUtils.sha256(
                (dataset.getId() + "|" + latestVersion.getVersionTag() + "|" + actualMerkleRoot + "|" + diffSignature)
                        .getBytes(StandardCharsets.UTF_8)
        );

        boolean duplicateUnresolved = securityIncidentRepository
                .findFirstByOrgIdAndTargetEntityTypeAndTargetEntityIdAndMismatchFingerprintAndStatusNot(
                        orgId,
                        "DATASET",
                        dataset.getId(),
                        mismatchFingerprint,
                        IncidentStatus.RESOLVED
                )
                .isPresent();
        if (duplicateUnresolved) {
            return;
        }

        int modified = countCategory(diffEntries, DiffCategory.MODIFIED);
        int added = countCategory(diffEntries, DiffCategory.ADDED);
        int deleted = countCategory(diffEntries, DiffCategory.DELETED);
        int renamed = countCategory(diffEntries, DiffCategory.RENAMED);
        int nearDuplicate = countCategory(diffEntries, DiffCategory.NEAR_DUPLICATE);
        int duplicate = countCategory(diffEntries, DiffCategory.DUPLICATE);

        String affectedFiles = mismatchedEntries.stream()
                .map(FileDiffEntry::fileName)
                .distinct()
                .collect(Collectors.joining(", "));

        String expectedHashes = mismatchedEntries.stream()
                .filter(e -> e.expectedHash() != null && !e.expectedHash().isBlank())
                .map(e -> e.fileName() + "=" + e.expectedHash())
                .collect(Collectors.joining("; "));

        String observedHashes = mismatchedEntries.stream()
                .filter(e -> e.actualHash() != null && !e.actualHash().isBlank())
                .map(e -> e.fileName() + "=" + e.actualHash())
                .collect(Collectors.joining("; "));

        List<String> summaryParts = new ArrayList<>();
        if (modified > 0) summaryParts.add(modified + " modified");
        if (added > 0) summaryParts.add(added + " added");
        if (deleted > 0) summaryParts.add(deleted + " deleted");
        if (renamed > 0) summaryParts.add(renamed + " renamed");
        if (nearDuplicate > 0) summaryParts.add(nearDuplicate + " near-duplicate");
        if (duplicate > 0) summaryParts.add(duplicate + " duplicate");

        String explanation = String.format(
                "Merkle root mismatch during batch verification by %s (%s). Expected root %s, observed %s. Affected file(s): %s.",
                verifiedBy,
                summaryParts.isEmpty() ? "integrity check failed" : String.join(", ", summaryParts),
                truncate(latestVersion.getMerkleRoot(), 16) + "...",
                truncate(actualMerkleRoot, 16) + "...",
                truncate(affectedFiles.isBlank() ? "N/A" : affectedFiles, 240)
        );

        String severity = (modified > 0 || deleted > 0) ? "CRITICAL" : "HIGH";
        Long userId = TenantContext.get() != null ? TenantContext.get().userId() : null;

        securityIncidentRepository.save(SecurityIncident.builder()
                .orgId(orgId)
                .createdByUserId(userId)
                .incidentType("DATASET_INTEGRITY_MISMATCH")
                .severity(severity)
                .targetEntityType("DATASET")
                .targetEntityId(dataset.getId())
                .actor(truncate(verifiedBy, 255))
                .title(truncate("Dataset integrity mismatch on " + dataset.getName() + " (" + latestVersion.getVersionTag() + ")", 255))
                .description(truncate(explanation, 1000))
                .recommendedAction("Inspect modified/added/deleted dataset files, verify contributor source, and run a clean baseline re-verification before resolving.")
                .status(IncidentStatus.OPEN)
                .resolved(false)
                .timestamp(verifiedAt)
                .datasetName(truncate(dataset.getName(), 255))
                .datasetVersion(truncate(latestVersion.getVersionTag(), 64))
                .expectedMerkleRoot(truncate(latestVersion.getMerkleRoot(), 64))
                .observedMerkleRoot(truncate(actualMerkleRoot, 64))
                .affectedFilenames(truncate(affectedFiles, 2000))
                .expectedSha256List(truncate(expectedHashes, 4000))
                .observedSha256List(truncate(observedHashes, 4000))
                .modifiedCount(modified)
                .addedCount(added)
                .deletedCount(deleted)
                .renamedCount(renamed)
                .mismatchFingerprint(mismatchFingerprint)
                .build());
    }

    private int countCategory(List<FileDiffEntry> entries, DiffCategory category) {
        return (int) entries.stream().filter(entry -> entry.category() == category).count();
    }

    private record FileUploadEntry(String fileName, byte[] bytes) {
    }

    private record ProcessedFile(String fileName, String sha256, String dHash, Long fileSize) {
    }

    private record NearDuplicateMatch(DatasetAsset asset, int distance) {
    }
}
