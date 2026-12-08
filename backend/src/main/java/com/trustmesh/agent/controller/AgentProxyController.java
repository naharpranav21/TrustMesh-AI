package com.trustmesh.agent.controller;

import com.trustmesh.agent.dto.AgentChatRequest;
import com.trustmesh.agent.dto.AgentChatResponse;
import com.trustmesh.agent.dto.RemediationRequest;
import com.trustmesh.agent.dto.RemediationResponse;
import com.trustmesh.agent.service.AgentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/agent")
@RequiredArgsConstructor
public class AgentProxyController {

    private final AgentService agentService;

    @PostMapping("/chat")
    public AgentChatResponse chat(
            @RequestBody AgentChatRequest request,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorizationHeader
    ) {
        return agentService.chat(request, authorizationHeader);
    }

    @PostMapping("/remediate")
    public RemediationResponse remediate(@RequestBody RemediationRequest request) {
        return agentService.remediate(request);
    }
}
