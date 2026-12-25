package com.trustmesh.model.controller;

import com.trustmesh.model.dto.ModelIntegrityResponse;
import com.trustmesh.model.dto.ModelVerificationRecordResponse;
import com.trustmesh.model.dto.ModelVersionResponse;
import com.trustmesh.model.dto.RegisterModelRequest;
import com.trustmesh.model.dto.VerifyModelIntegrityRequest;
import com.trustmesh.model.service.ModelIntegrityService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/models")
@RequiredArgsConstructor
public class ModelController {

    private final ModelIntegrityService modelIntegrityService;

    @GetMapping
    public List<ModelVersionResponse> listModels() {
        return modelIntegrityService.listModels();
    }

    @GetMapping("/history")
    public List<ModelVerificationRecordResponse> listAllHistory() {
        return modelIntegrityService.listAllOrgHistory();
    }

    @GetMapping("/{versionId}")
    public ModelVersionResponse getModel(@PathVariable Long versionId) {
        return modelIntegrityService.getModel(versionId);
    }

    @GetMapping("/{versionId}/history")
    public List<ModelVerificationRecordResponse> listModelHistory(@PathVariable Long versionId) {
        return modelIntegrityService.listModelHistory(versionId);
    }

    @PostMapping(value = "/register", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ModelVersionResponse> registerModelMultipart(
            @RequestParam(value = "modelName", required = false) String modelName,
            @RequestParam(value = "name", required = false) String name,
            @RequestParam("versionTag") String versionTag,
            @RequestParam(value = "trainingDatasetVersionId", required = false) Long trainingDatasetVersionId,
            @RequestParam(value = "trainingDatasetVersion", required = false) String trainingDatasetVersion,
            @RequestParam(value = "datasetVersion", required = false) String datasetVersion,
            @RequestParam(value = "sha256Fingerprint", required = false) String sha256Fingerprint,
            @RequestParam(value = "digitalSignature", required = false) String digitalSignature,
            @RequestParam(value = "publicKeyPem", required = false) String publicKeyPem,
            @RequestParam(value = "architectureMeta", required = false) String architectureMeta,
            @RequestParam(value = "contributor", required = false) String contributor,
            @RequestParam(value = "file", required = false) MultipartFile file
    ) {
        RegisterModelRequest request = new RegisterModelRequest(
                modelName,
                name,
                versionTag,
                trainingDatasetVersionId,
                trainingDatasetVersion,
                datasetVersion,
                sha256Fingerprint,
                null,
                digitalSignature,
                publicKeyPem,
                architectureMeta,
                contributor
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(modelIntegrityService.registerModel(request, file));
    }

    @PostMapping(value = "/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ModelVersionResponse> registerModelJson(
            @RequestBody RegisterModelRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(modelIntegrityService.registerModel(request, null));
    }

    @PostMapping("/{versionId}/approve")
    public ModelVersionResponse approveModel(@PathVariable Long versionId) {
        return modelIntegrityService.approveModel(versionId);
    }

    @PostMapping(value = "/{versionId}/verify-integrity", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ModelIntegrityResponse verifyIntegrityMultipart(
            @PathVariable Long versionId,
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "sha256", required = false) String sha256
    ) {
        return modelIntegrityService.verifyIntegrity(versionId, file, sha256);
    }

    @PostMapping(value = "/{versionId}/verify-integrity", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ModelIntegrityResponse verifyIntegrityJson(
            @PathVariable Long versionId,
            @RequestBody VerifyModelIntegrityRequest request
    ) {
        String suppliedSha256 = request.sha256() != null ? request.sha256()
                : request.actualSha256() != null ? request.actualSha256()
                : request.sha256Fingerprint();
        return modelIntegrityService.verifyIntegrity(versionId, null, suppliedSha256);
    }

    @DeleteMapping("/{versionId}")
    public ResponseEntity<Void> deleteModel(@PathVariable Long versionId) {
        modelIntegrityService.deleteModel(versionId);
        return ResponseEntity.noContent().build();
    }
}
