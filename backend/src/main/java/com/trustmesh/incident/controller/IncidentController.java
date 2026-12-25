package com.trustmesh.incident.controller;

import com.trustmesh.incident.dto.IncidentResponse;
import com.trustmesh.incident.dto.UpdateIncidentStatusRequest;
import com.trustmesh.incident.service.IncidentManagementService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/incidents")
@RequiredArgsConstructor
public class IncidentController {

    private final IncidentManagementService incidentManagementService;

    @GetMapping
    public List<IncidentResponse> listIncidents(
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "severity", required = false) String severity,
            @RequestParam(value = "q", required = false) String q
    ) {
        return incidentManagementService.listIncidents(status, category, severity, q);
    }

    @GetMapping("/{incidentId}")
    public IncidentResponse getIncident(@PathVariable Long incidentId) {
        return incidentManagementService.getIncident(incidentId);
    }

    @PatchMapping("/{incidentId}/status")
    public IncidentResponse patchIncidentStatus(
            @PathVariable Long incidentId,
            @RequestBody UpdateIncidentStatusRequest request
    ) {
        return incidentManagementService.updateStatus(incidentId, request);
    }

    @PostMapping("/{incidentId}/status")
    public IncidentResponse postIncidentStatus(
            @PathVariable Long incidentId,
            @RequestBody UpdateIncidentStatusRequest request
    ) {
        return incidentManagementService.updateStatus(incidentId, request);
    }
}
