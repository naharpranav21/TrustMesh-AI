package com.trustmesh.agent.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record SuggestedActionDto(
        String label,
        @JsonProperty("action_type") String actionType,
        @JsonProperty("target_id") String targetId
) {
}
