package com.trustmesh.agent.dto;

public record RemediationResponse(
        boolean success,
        String actionType,
        String targetId,
        String status,
        String message,
        Long auditIncidentId
) {
}
