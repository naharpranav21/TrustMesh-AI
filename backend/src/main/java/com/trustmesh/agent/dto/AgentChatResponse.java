package com.trustmesh.agent.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record AgentChatResponse(
        String reply,
        @JsonProperty("tools_used") List<String> toolsUsed,
        @JsonProperty("suggested_action") SuggestedActionDto suggestedAction,
        @JsonProperty("forecast_alert") String forecastAlert,
        @JsonProperty("guardrail_triggered") boolean guardrailTriggered,
        String mode
) {
}
