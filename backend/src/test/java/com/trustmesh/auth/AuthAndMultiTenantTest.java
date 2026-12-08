package com.trustmesh.auth;

import com.trustmesh.auth.security.JwtAuthFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class AuthAndMultiTenantTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtAuthFilter jwtAuthFilter;

    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(jwtAuthFilter)
                .build();
    }

    @Test
    void unauthenticatedRequestsReturn401() throws Exception {
        mockMvc.perform(get("/api/datasets"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tenantIsolationPreventsCrossCompanyAccess() throws Exception {
        String aeroToken = login("admin@aerovision.ai", "Password123!");
        String medToken = login("admin@medscan.io", "Password123!");

        // AeroVision sees fin-risk-train, NOT chest-xray-triage
        MvcResult aeroDatasets = mockMvc.perform(get("/api/datasets")
                        .header("Authorization", "Bearer " + aeroToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem("fin-risk-train")))
                .andExpect(jsonPath("$[*].name", not(hasItem("chest-xray-triage"))))
                .andReturn();

        // MedScan sees chest-xray-triage, NOT fin-risk-train
        MvcResult medDatasets = mockMvc.perform(get("/api/datasets")
                        .header("Authorization", "Bearer " + medToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem("chest-xray-triage")))
                .andExpect(jsonPath("$[*].name", not(hasItem("fin-risk-train"))))
                .andReturn();

        long medDatasetId = objectMapper.readTree(medDatasets.getResponse().getContentAsString())
                .get(0).get("id").asLong();
        long aeroDatasetId = objectMapper.readTree(aeroDatasets.getResponse().getContentAsString())
                .get(0).get("id").asLong();

        // Cross-tenant direct ID fetch returns 404
        mockMvc.perform(get("/api/datasets/{id}", medDatasetId)
                        .header("Authorization", "Bearer " + aeroToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/datasets/{id}", aeroDatasetId)
                        .header("Authorization", "Bearer " + medToken))
                .andExpect(status().isNotFound());

        // Cross-tenant model isolation
        MvcResult medModels = mockMvc.perform(get("/api/models")
                        .header("Authorization", "Bearer " + medToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].modelName", hasItem("radiology-triage-vit")))
                .andExpect(jsonPath("$[*].modelName", not(hasItem("credit-scorer"))))
                .andReturn();

        long medModelId = objectMapper.readTree(medModels.getResponse().getContentAsString())
                .get(0).get("id").asLong();

        mockMvc.perform(get("/api/models/{id}", medModelId)
                        .header("Authorization", "Bearer " + aeroToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void rbacEnforcesApprovalAndAuditorReadOnlyRules() throws Exception {
        String engineerToken = login("engineer@aerovision.ai", "Password123!");
        String approverToken = login("approver@aerovision.ai", "Password123!");
        String adminToken = login("admin@aerovision.ai", "Password123!");

        // ML_ENGINEER registers a model -> PENDING
        MvcResult regRes = mockMvc.perform(post("/api/models/register")
                        .header("Authorization", "Bearer " + engineerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "modelName": "rbac-test-model",
                                  "versionTag": "v1.0.0",
                                  "sha256Fingerprint": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.approvalStatus").value("PENDING"))
                .andReturn();

        long modelId = objectMapper.readTree(regRes.getResponse().getContentAsString()).get("id").asLong();

        // ML_ENGINEER cannot approve -> 403 Forbidden
        mockMvc.perform(post("/api/models/{id}/approve", modelId)
                        .header("Authorization", "Bearer " + engineerToken))
                .andExpect(status().isForbidden());

        // SECURITY_APPROVER can approve -> 200 OK + RSA signed with org key
        mockMvc.perform(post("/api/models/{id}/approve", modelId)
                        .header("Authorization", "Bearer " + approverToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("APPROVED"))
                .andExpect(jsonPath("$.signatureVerified").value(true));

        // ORG_ADMIN creates an AUDITOR user
        mockMvc.perform(post("/api/auth/users")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "External Auditor",
                                  "email": "auditor@aerovision.ai",
                                  "password": "Password123!",
                                  "role": "AUDITOR"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("AUDITOR"));

        // Non-admin cannot list users -> 403
        mockMvc.perform(get("/api/auth/users")
                        .header("Authorization", "Bearer " + engineerToken))
                .andExpect(status().isForbidden());

        String auditorToken = login("auditor@aerovision.ai", "Password123!");

        // AUDITOR can read datasets
        mockMvc.perform(get("/api/datasets")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());

        // AUDITOR cannot write datasets -> 403
        mockMvc.perform(multipart("/api/datasets/register")
                        .file(new MockMultipartFile("files", "test.bin", "application/octet-stream", "x".getBytes(StandardCharsets.UTF_8)))
                        .header("Authorization", "Bearer " + auditorToken)
                        .param("datasetName", "auditor-blocked"))
                .andExpect(status().isForbidden());
    }

    @Test
    void registerCompanyCreatesIsolatedOrgAndAdminToken() throws Exception {
        MvcResult regRes = mockMvc.perform(post("/api/auth/register-company")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "companyName": "Quantum BioLabs",
                                  "fullName": "Dr. Kai Mercer",
                                  "email": "kai@quantumbio.ai",
                                  "password": "Password123!"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.orgName").value("Quantum BioLabs"))
                .andExpect(jsonPath("$.user.role").value("ORG_ADMIN"))
                .andReturn();

        JsonNode json = objectMapper.readTree(regRes.getResponse().getContentAsString());
        String newOrgToken = json.get("token").asString();

        // New org starts with zero datasets (strict isolation)
        mockMvc.perform(get("/api/datasets")
                        .header("Authorization", "Bearer " + newOrgToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // /api/auth/me returns current user
        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + newOrgToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("kai@quantumbio.ai"));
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
