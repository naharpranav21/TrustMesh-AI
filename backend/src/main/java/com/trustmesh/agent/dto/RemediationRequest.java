package com.trustmesh.agent.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record RemediationRequest(
        String actionType,
        @JsonProperty("action_type") String actionTypeSnake,
        String targetId,
        @JsonProperty("target_id") String targetIdSnake,
        String reason
) {
    public String resolvedActionType() {
        if (actionType != null && !actionType.isBlank()) {
            return actionType.trim().toUpperCase();
        }
        if (actionTypeSnake != null && !actionTypeSnake.isBlank()) {
            return actionTypeSnake.trim().toUpperCase();
        }
        return "";
    }

    public String resolvedTargetId() {
        if (targetId != null && !targetId.isBlank()) {
            return targetId.trim();
        }
        if (targetIdSnake != null && !targetIdSnake.isBlank()) {
            return targetIdSnake.trim();
        }
        return "latest";
    }
}
