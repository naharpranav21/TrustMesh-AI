package com.trustmesh.agent.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

public record AgentChatRequest(
        String message,
        List<Map<String, Object>> history,
        @JsonProperty("auto_execute") Boolean autoExecute
) {
}
