package com.trustmesh.incident;

import com.trustmesh.auth.security.JwtAuthFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class IncidentControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtAuthFilter jwtAuthFilter;

    private MockMvc mockMvc;
    private String approverHeader;
    private String engineerHeader;
    private String medAdminHeader;

    @BeforeEach
    void setup() throws Exception {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(jwtAuthFilter)
                .build();
        this.approverHeader = "Bearer " + login("approver@aerovision.ai", "Password123!");
        this.engineerHeader = "Bearer " + login("engineer@aerovision.ai", "Password123!");
        this.medAdminHeader = "Bearer " + login("admin@medscan.io", "Password123!");
    }

    private String login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asString();
    }

    @Test
    void filtersSearchesAndEnforcesRbacOnIncidentResolution() throws Exception {
        // Create an isolated model and trigger a tamper incident so seeded alerts are untouched
        MvcResult modelRes = mockMvc.perform(post("/api/models/register")
                        .header("Authorization", approverHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "modelName": "incident-lifecycle-model",
                                  "versionTag": "v1.0.0",
                                  "sha256Fingerprint": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        long modelId = objectMapper.readTree(modelRes.getResponse().getContentAsString()).get("id").asLong();

        MvcResult verifyRes = mockMvc.perform(post("/api/models/{id}/verify-integrity", modelId)
                        .header("Authorization", approverHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sha256\":\"cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("TAMPER"))
                .andReturn();
        long incidentId = objectMapper.readTree(verifyRes.getResponse().getContentAsString()).get("incidentId").asLong();

        // Filter & search incidents
        mockMvc.perform(get("/api/incidents")
                        .header("Authorization", approverHeader)
                        .param("status", "OPEN")
                        .param("q", "incident-lifecycle-model"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$[0].id").value(incidentId))
                .andExpect(jsonPath("$[0].recommendedAction").isNotEmpty());

        // Cross-tenant access must return 404
        mockMvc.perform(get("/api/incidents/{id}", incidentId)
                        .header("Authorization", medAdminHeader))
                .andExpect(status().isNotFound());

        // ML_ENGINEER cannot resolve incidents -> 403 Forbidden
        mockMvc.perform(patch("/api/incidents/{id}/status", incidentId)
                        .header("Authorization", engineerHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\",\"notes\":\"Unauthorized attempt\"}"))
                .andExpect(status().isForbidden());

        // SECURITY_APPROVER transitions OPEN -> INVESTIGATING -> RESOLVED
        mockMvc.perform(patch("/api/incidents/{id}/status", incidentId)
                        .header("Authorization", approverHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"INVESTIGATING\",\"notes\":\"Inspecting model file host\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INVESTIGATING"))
                .andExpect(jsonPath("$.resolved").value(false));

        mockMvc.perform(patch("/api/incidents/{id}/status", incidentId)
                        .header("Authorization", approverHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\",\"notes\":\"Restored baseline artifact\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolved").value(true))
                .andExpect(jsonPath("$.resolvedBy").value("approver@aerovision.ai"))
                .andExpect(jsonPath("$.resolutionTimestamp").isNotEmpty());

        // Malformed JSON error payload check (Phase 10 failure handling)
        mockMvc.perform(patch("/api/incidents/{id}/status", incidentId)
                        .header("Authorization", approverHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{broken-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Malformed JSON request payload."));
    }
}
