package com.trustmesh.inference;

import com.trustmesh.auth.security.JwtAuthFilter;
import com.trustmesh.inference.entity.VerificationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class InferenceAndProvenanceControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtAuthFilter jwtAuthFilter;

    private MockMvc mockMvc;
    private String authHeader;

    @BeforeEach
    void setup() throws Exception {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(jwtAuthFilter)
                .build();
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"approver@aerovision.ai\",\"password\":\"Password123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        this.authHeader = "Bearer " + objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("token").asString();
    }

    @Test
    void seededDashboardAndTraceEndpointsReturnFullLineage() throws Exception {
        mockMvc.perform(get("/api/provenance/dashboard-summary").header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verifiedDatasets").value(greaterThanOrEqualTo(2)))
                .andExpect(jsonPath("$.approvedModels").value(greaterThanOrEqualTo(2)))
                .andExpect(jsonPath("$.flaggedModels").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.totalInferences").value(greaterThanOrEqualTo(15)))
                .andExpect(jsonPath("$.tamperAlerts").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.driftAlerts").value(greaterThanOrEqualTo(2)))
                .andExpect(jsonPath("$.pipelineHealth.datasetMerkleVerificationRate").isNumber())
                .andExpect(jsonPath("$.incidents.length()").value(greaterThanOrEqualTo(3)));

        // Verify filtered inferences endpoint
        MvcResult driftRes = mockMvc.perform(get("/api/inferences")
                        .header("Authorization", authHeader)
                        .param("status", VerificationStatus.DRIFT_DETECTED.name()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(2))))
                .andReturn();

        JsonNode driftList = objectMapper.readTree(driftRes.getResponse().getContentAsString());
        long driftInferenceId = driftList.get(0).get("id").asLong();

        // Trace the drift inference back through ModelVersion -> DatasetVersion -> Dataset
        MvcResult traceRes = mockMvc.perform(get("/api/provenance/trace/{id}", driftInferenceId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inferenceEvent.verificationStatus").value("DRIFT_DETECTED"))
                .andExpect(jsonPath("$.modelArtifact.hashMatch").value(true))
                .andExpect(jsonPath("$.trainingDataset.merkleRoot").isNotEmpty())
                .andExpect(jsonPath("$.attribution.datasetContributor").isNotEmpty())
                .andExpect(jsonPath("$.attribution.modelContributor").isNotEmpty())
                .andReturn();

        JsonNode traceJson = objectMapper.readTree(traceRes.getResponse().getContentAsString());
        assertEquals(driftInferenceId, traceJson.get("inferenceId").asLong());
    }

    @Test
    void logInferenceDetectsStatisticalDriftAndUnauthorizedModelHash() throws Exception {
        // Register a clean model version for isolated rolling baseline testing
        String modelHash = "a1b2c3d4e5f60718293a4b5c6d7e8f9011223344556677889900aabbccddeeff";
        MvcResult modelRes = mockMvc.perform(post("/api/models/register")
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "modelName": "drift-probe-model",
                                  "versionTag": "v1.0.0",
                                  "sha256Fingerprint": "%s",
                                  "contributor": "qa@trustmesh.ai"
                                }
                                """.formatted(modelHash)))
                .andExpect(status().isCreated())
                .andReturn();

        long modelVersionId = objectMapper.readTree(modelRes.getResponse().getContentAsString())
                .get("id").asLong();

        // Log 4 normal baseline inferences
        double[] baselineConfs = {0.94, 0.95, 0.93, 0.94};
        double[] baselineBrightness = {120.0, 122.0, 121.0, 123.0};
        for (int i = 0; i < baselineConfs.length; i++) {
            mockMvc.perform(post("/api/inferences/log")
                            .header("Authorization", authHeader)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "modelVersionId": %d,
                                      "inputImageHash": "1111222233334444555566667777888899990000aaaabbbbccccddddeeeeffff",
                                      "inputBrightnessMean": %s,
                                      "outputPrediction": "NORMAL",
                                      "confidenceScore": %s,
                                      "modelFingerprintUsed": "%s",
                                      "executionEnv": "test-host-1"
                                    }
                                    """.formatted(modelVersionId, baselineBrightness[i], baselineConfs[i], modelHash)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.verificationStatus").value("TRUSTED"));
        }

        // Log an outlier > 2.5 standard deviations away -> DRIFT_DETECTED
        MvcResult driftRes = mockMvc.perform(post("/api/inferences/log")
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "modelVersionId": %d,
                                  "inputImageHash": "2222333344445555666677778888999900001111aaaabbbbccccddddeeeeffff",
                                  "inputBrightnessMean": 122.0,
                                  "outputPrediction": "REVIEW",
                                  "confidenceScore": 0.55,
                                  "modelFingerprintUsed": "%s",
                                  "executionEnv": "test-host-1"
                                }
                                """.formatted(modelVersionId, modelHash)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.verificationStatus").value("DRIFT_DETECTED"))
                .andReturn();

        long driftLogId = objectMapper.readTree(driftRes.getResponse().getContentAsString()).get("id").asLong();
        assertTrue(driftLogId > 0);

        // Log inference with mismatched model fingerprint -> MODEL_MISMATCH + TAMPER trace
        MvcResult mismatchRes = mockMvc.perform(post("/api/inferences/log")
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "modelVersionId": %d,
                                  "inputImageHash": "3333444455556666777788889999000011112222aaaabbbbccccddddeeeeffff",
                                  "inputBrightnessMean": 122.0,
                                  "outputPrediction": "NORMAL",
                                  "confidenceScore": 0.94,
                                  "modelFingerprintUsed": "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff",
                                  "executionEnv": "rogue-host-9"
                                }
                                """.formatted(modelVersionId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.verificationStatus").value("MODEL_MISMATCH"))
                .andReturn();

        long mismatchLogId = objectMapper.readTree(mismatchRes.getResponse().getContentAsString()).get("id").asLong();
        MvcResult mismatchTrace = mockMvc.perform(get("/api/provenance/trace/{id}", mismatchLogId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andReturn();
        assertFalse(objectMapper.readTree(mismatchTrace.getResponse().getContentAsString())
                .get("modelArtifact").get("hashMatch").asBoolean());
    }
}
