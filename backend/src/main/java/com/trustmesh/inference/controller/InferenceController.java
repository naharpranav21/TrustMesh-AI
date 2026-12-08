package com.trustmesh.inference.controller;

import com.trustmesh.inference.dto.InferenceLogResponse;
import com.trustmesh.inference.dto.LogInferenceRequest;
import com.trustmesh.inference.service.InferenceMonitoringService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/inferences")
@RequiredArgsConstructor
public class InferenceController {

    private final InferenceMonitoringService inferenceMonitoringService;

    @GetMapping
    public List<InferenceLogResponse> listInferences(
            @RequestParam(value = "status", required = false) String status
    ) {
        return inferenceMonitoringService.listInferences(status);
    }

    @GetMapping("/{id}")
    public InferenceLogResponse getInference(@PathVariable Long id) {
        return inferenceMonitoringService.getInference(id);
    }

    @PostMapping("/log")
    public ResponseEntity<InferenceLogResponse> logInference(@RequestBody LogInferenceRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(inferenceMonitoringService.logInference(request));
    }
}
