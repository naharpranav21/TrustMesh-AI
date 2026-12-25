package com.trustmesh.agent;

import com.trustmesh.auth.security.JwtAuthFilter;
import com.trustmesh.model.entity.ApprovalStatus;
import com.trustmesh.model.entity.ModelVersion;
import com.trustmesh.model.repository.ModelVersionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AgentControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtAuthFilter jwtAuthFilter;

    @Autowired
    private ModelVersionRepository modelVersionRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(jwtAuthFilter)
                .build();
    }

    @Test
    void agentChatAndRemediationRespectTenantAndRbac() throws Exception {
        String approverToken = login("approver@aerovision.ai", "Password123!");
        String engineerToken = login("engineer@aerovision.ai", "Password123!");

        // Off-topic prompt triggers guardrail cleanly
        mockMvc.perform(post("/api/agent/chat")
                        .header("Authorization", "Bearer " + approverToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "message": "Write me a pizza recipe for tonight",
                                  "history": [],
                                  "auto_execute": false
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guardrail_triggered").value(true))
                .andExpect(jsonPath("$.mode").value("guardrail-blocked"));

        mockMvc.perform(post("/api/agent/chat")
                        .header("Authorization", "Bearer " + approverToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "message": "Why did the last alert trigger and trace latest prediction?",
                                  "history": [],
                                  "auto_execute": false
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").isNotEmpty())
                .andExpect(jsonPath("$.tools_used", hasItem("get_recent_incidents")));

        ModelVersion flaggedModel = modelVersionRepository.findAll().stream()
                .filter(m -> m.getApprovalStatus() == ApprovalStatus.FLAGGED)
                .findFirst()
                .orElseThrow();

        // ML_ENGINEER cannot execute ROLLBACK_MODEL -> 403 Forbidden
        mockMvc.perform(post("/api/agent/remediate")
                        .header("Authorization", "Bearer " + engineerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actionType": "ROLLBACK_MODEL",
                                  "targetId": "%d"
                                }
                                """.formatted(flaggedModel.getId())))
                .andExpect(status().isForbidden());

        // SECURITY_APPROVER can execute ROLLBACK_MODEL -> 200 OK
        mockMvc.perform(post("/api/agent/remediate")
                        .header("Authorization", "Bearer " + approverToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actionType": "ROLLBACK_MODEL",
                                  "targetId": "%d"
                                }
                                """.formatted(flaggedModel.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("APPROVED"));

        ModelVersion restored = modelVersionRepository.findById(flaggedModel.getId()).orElseThrow();
        assertEquals(ApprovalStatus.APPROVED, restored.getApprovalStatus());
        assertTrue(restored.isSignatureVerified());
    }

    private String login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asString();
    }
}
