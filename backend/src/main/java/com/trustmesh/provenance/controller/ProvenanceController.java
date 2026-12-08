package com.trustmesh.provenance.controller;

import com.trustmesh.provenance.dto.DashboardSummaryResponse;
import com.trustmesh.provenance.dto.DashboardSummaryResponse.SecurityIncidentResponse;
import com.trustmesh.provenance.dto.ProvenanceTraceResponse;
import com.trustmesh.provenance.service.ProvenanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/provenance")
@RequiredArgsConstructor
public class ProvenanceController {

    private final ProvenanceService provenanceService;

    @GetMapping("/trace/{inferenceId}")
    public ProvenanceTraceResponse traceInference(@PathVariable Long inferenceId) {
        return provenanceService.traceInference(inferenceId);
    }

    @GetMapping("/dashboard-summary")
    public DashboardSummaryResponse getDashboardSummary() {
        return provenanceService.getDashboardSummary();
    }

    @GetMapping
    public List<SecurityIncidentResponse> listIncidents() {
        return provenanceService.listIncidents();
    }
}
