package com.trustmesh.dataset.controller;

import com.trustmesh.dataset.dto.DatasetComparisonResponse;
import com.trustmesh.dataset.dto.DatasetSummaryResponse;
import com.trustmesh.dataset.dto.DatasetVerificationRecordResponse;
import com.trustmesh.dataset.dto.DatasetVerificationResponse;
import com.trustmesh.dataset.dto.DatasetVersionResponse;
import com.trustmesh.dataset.service.DatasetIntegrityService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/datasets")
@RequiredArgsConstructor
public class DatasetController {

    private final DatasetIntegrityService datasetIntegrityService;

    @PostMapping(value = "/register", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DatasetSummaryResponse> registerDataset(
            @RequestParam(value = "datasetName", required = false) String datasetName,
            @RequestParam(value = "name", required = false) String name,
            @RequestParam(value = "contributor", required = false) String contributor,
            @RequestParam(value = "contributorName", required = false) String contributorName,
            @RequestParam(value = "sourceClaim", required = false) String sourceClaim,
            @RequestParam("files") List<MultipartFile> files
    ) {
        String resolvedName = (datasetName != null && !datasetName.isBlank()) ? datasetName : name;
        String resolvedContributor = (contributor != null && !contributor.isBlank()) ? contributor : contributorName;
        DatasetSummaryResponse response = datasetIntegrityService.registerDataset(
                resolvedName,
                resolvedContributor,
                sourceClaim,
                files
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping(value = "/{datasetId}/verify-upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public DatasetVerificationResponse verifyUpload(
            @PathVariable Long datasetId,
            @RequestParam(value = "contributor", required = false) String contributor,
            @RequestParam(value = "contributorName", required = false) String contributorName,
            @RequestParam("files") List<MultipartFile> files
    ) {
        String resolvedContributor = (contributor != null && !contributor.isBlank()) ? contributor : contributorName;
        return datasetIntegrityService.verifyUpload(datasetId, resolvedContributor, files);
    }

    @GetMapping
    public List<DatasetSummaryResponse> listDatasets() {
        return datasetIntegrityService.listDatasets();
    }

    @GetMapping("/{datasetId}")
    public DatasetSummaryResponse getDataset(@PathVariable Long datasetId) {
        return datasetIntegrityService.getDataset(datasetId);
    }

    @GetMapping("/{datasetId}/versions")
    public List<DatasetVersionResponse> listVersions(@PathVariable Long datasetId) {
        return datasetIntegrityService.listVersions(datasetId);
    }

    @GetMapping("/{datasetId}/history")
    public List<DatasetVerificationRecordResponse> listVerificationHistory(@PathVariable Long datasetId) {
        return datasetIntegrityService.listVerificationHistory(datasetId);
    }

    @GetMapping("/{datasetId}/compare")
    public DatasetComparisonResponse compareVersions(
            @PathVariable Long datasetId,
            @RequestParam(value = "baseVersionId", required = false) Long baseVersionId,
            @RequestParam(value = "targetVersionId", required = false) Long targetVersionId
    ) {
        return datasetIntegrityService.compareVersions(datasetId, baseVersionId, targetVersionId);
    }

    @DeleteMapping("/{datasetId}")
    public ResponseEntity<Void> deleteDataset(@PathVariable Long datasetId) {
        datasetIntegrityService.deleteDataset(datasetId);
        return ResponseEntity.noContent().build();
    }
}
