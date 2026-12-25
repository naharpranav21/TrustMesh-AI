package com.trustmesh.incident.dto;

public record UpdateIncidentStatusRequest(
        String status,
        String notes
) {
}
