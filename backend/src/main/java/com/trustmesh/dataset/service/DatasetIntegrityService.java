package com.trustmesh.dataset.service;

import com.trustmesh.auth.security.TenantContext;
import com.trustmesh.crypto.CryptoUtils;
import com.trustmesh.crypto.ImageFingerprintUtils;
import com.trustmesh.dataset.dto.DatasetAssetResponse;
import com.trustmesh.dataset.dto.DatasetSummaryResponse;
import com.trustmesh.dataset.dto.DatasetVerificationResponse;
import com.trustmesh.dataset.dto.DatasetVersionResponse;
import com.trustmesh.dataset.dto.DiffCategory;
import com.trustmesh.dataset.dto.FileDiffEntry;
import com.trustmesh.dataset.entity.Dataset;
import com.trustmesh.dataset.entity.DatasetAsset;
import com.trustmesh.dataset.entity.DatasetVersion;
import com.trustmesh.dataset.repository.DatasetRepository;
import com.trustmesh.dataset.repository.DatasetVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class DatasetIntegrityService {

    private static final int NEAR_DUPLICATE_MAX_DISTANCE = 5;

    private final DatasetRepository datasetRepository;
    private final DatasetVersionRepository versionRepository;

    @Transactional
    public DatasetSummaryResponse registerDataset(
            String datasetName,
            String contributor,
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
        Instant now = Instant.now();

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
                .createdAt(now)
                .build();

        List<String> sha256Hashes = new ArrayList<>(files.size());
        Set<String> seenFileNames = new HashSet<>();
        for (MultipartFile file : files) {
            String fileName = resolveFileName(file);
            if (!seenFileNames.add(fileName)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Duplicate filename in upload batch: " + fileName
                );
            }
            byte[] bytes = readBytes(file);
            String sha256 = CryptoUtils.sha256(bytes);
            String dHash = ImageFingerprintUtils.computePerceptualHash(bytes);
            sha256Hashes.add(sha256);

            DatasetAsset asset = DatasetAsset.builder()
                    .datasetVersion(version)
                    .fileName(fileName)
                    .sha256Hash(sha256)
                    .perceptualHash(dHash)
                    .fileSize((long) bytes.length)
                    .build();
            version.getAssets().add(asset);
        }

        version.setMerkleRoot(CryptoUtils.computeMerkleRoot(sha256Hashes));
        dataset.setStatus("VERIFIED");
        dataset.setUpdatedAt(now);
        dataset.getVersions().add(0, version);

        Dataset saved = datasetRepository.save(dataset);
        return toSummaryResponse(saved);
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

        List<DatasetAsset> baselineAssets = latestVersion.getAssets();
        Map<String, DatasetAsset> baselineByName = new LinkedHashMap<>();
        for (DatasetAsset asset : baselineAssets) {
            baselineByName.put(asset.getFileName(), asset);
        }

        Set<Long> matchedBaselineIds = new HashSet<>();
        List<FileDiffEntry> diffEntries = new ArrayList<>();
        List<String> uploadedHashes = new ArrayList<>(files.size());

        for (MultipartFile file : files) {
            byte[] bytes = readBytes(file);
            String fileName = resolveFileName(file);
            String actualSha256 = CryptoUtils.sha256(bytes);
            String actualDHash = ImageFingerprintUtils.computePerceptualHash(bytes);
            uploadedHashes.add(actualSha256);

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
                continue;
            }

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

        String actualMerkleRoot = CryptoUtils.computeMerkleRoot(uploadedHashes);
        boolean merkleMatch = latestVersion.getMerkleRoot().equals(actualMerkleRoot);

        String updatedStatus = resolveDatasetStatus(merkleMatch, diffEntries);
        dataset.setStatus(updatedStatus);
        dataset.setUpdatedAt(Instant.now());
        datasetRepository.save(dataset);

        return new DatasetVerificationResponse(
                dataset.getId(),
                dataset.getName(),
                latestVersion.getVersionTag(),
                merkleMatch,
                latestVersion.getMerkleRoot(),
                actualMerkleRoot,
                normalizeContributor(contributor),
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
                                        asset.getFileSize()
                                ))
                                .toList()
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
        List<DatasetVersion> versions = dataset.getVersions();
        DatasetVersion latest = versions.isEmpty() ? null : versions.getFirst();

        return new DatasetSummaryResponse(
                dataset.getId(),
                dataset.getName(),
                versions.size(),
                latest != null ? latest.getMerkleRoot() : "",
                latest != null ? latest.getContributor() : "anonymous",
                dataset.getStatus(),
                dataset.getUpdatedAt()
        );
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
        return (original != null && !original.isBlank()) ? original : "unnamed-file";
    }

    private String normalizeContributor(String contributor) {
        return (contributor != null && !contributor.isBlank()) ? contributor.trim() : "anonymous";
    }

    private record NearDuplicateMatch(DatasetAsset asset, int distance) {
    }
}
